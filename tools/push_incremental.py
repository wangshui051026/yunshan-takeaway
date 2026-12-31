#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""
增量推送：只上传「与远端不同」的文件，其余复用远端已存在的 blob sha。

为什么这么写：
  上一版（push_via_api.py）把 459 个文件全量重传，触发 GitHub 二级限流
  （secondary rate limit，403）。限流是按「短时间内的写请求数」算的，
  全量重传是最差的策略。

  正确做法是：
    1. 拿远端 HEAD 的 tree（recursive=1），得到每个 path 的 blob sha
    2. 对本地每个文件算 git 的 blob sha（git hash-object）
    3. 只有 sha 不一致的才上传；一致的直接复用远端 sha
    4. 一次 commit 提交整棵树

  这样请求数从「文件总数」降到「变更文件数 + 3」。

方法名说明：git 的 blob sha = sha1("blob <len>\\0" + content)，
可以直接用 `git hash-object <file>` 拿到，不必自己实现。

用法：
    python tools/push_incremental.py <TOKEN> [--owner] [--repo] [--branch]
"""
import argparse
import base64
import json
import os
import subprocess
import sys
import time
import urllib.error
import urllib.request

API = 'https://api.github.com'
REPO_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RETRIES = 5


def die(msg):
    print('ERROR: ' + msg)
    sys.exit(1)


def api(path, token, method='GET', payload=None, retries=RETRIES, quiet404=True):
    url = path if path.startswith('http') else API + path
    data = json.dumps(payload).encode('utf-8') if payload is not None else None
    last = None
    for attempt in range(retries):
        req = urllib.request.Request(url, data=data, method=method)
        req.add_header('Authorization', 'Bearer ' + token)
        req.add_header('Accept', 'application/vnd.github+json')
        req.add_header('X-GitHub-Api-Version', '2022-11-28')
        if data is not None:
            req.add_header('Content-Type', 'application/json')
        try:
            with urllib.request.urlopen(req, timeout=60) as r:
                body = r.read().decode('utf-8')
                return json.loads(body) if body else {}
        except urllib.error.HTTPError as e:
            detail = e.read().decode('utf-8', 'replace')
            if e.code == 404 and quiet404:
                return None
            # 403 二级限流 / 5xx 都值得等待后重试
            if e.code in (403, 429, 500, 502, 503, 504):
                wait = 5 * (attempt + 1)
                print('    [%d] 等 %ds 重试… (%s)' % (e.code, wait, detail[:80]))
                time.sleep(wait)
                last = detail[:200]
                continue
            die('%s %s -> HTTP %d\n%s' % (method, path, e.code, detail[:600]))
        except (urllib.error.URLError, OSError) as e:
            last = str(e)
            wait = 4 * (attempt + 1)
            print('    [net] 等 %ds 重试… (%s)' % (wait, last[:80]))
            time.sleep(wait)
    die('重试 %d 次仍失败：%s' % (retries, last))


def git(*args):
    out = subprocess.check_output(['git'] + list(args), cwd=REPO_ROOT)
    return out


def local_files():
    """返回 [(rel_path, git_blob_sha)]，用 -z 避免中文路径转义。"""
    raw = git('ls-files', '-z')
    paths = [p.decode('utf-8') for p in raw.split(b'\x00') if p]
    result = []
    for rel in paths:
        full = os.path.join(REPO_ROOT, rel.replace('/', os.sep))
        if not os.path.isfile(full):
            continue
        sha = git('hash-object', '--', rel).decode('ascii').strip()
        result.append((rel, sha))
    return result


def remote_tree(owner, repo, token, branch):
    """返回 {path: sha}；分支不存在时返回 {}。"""
    ref = api('/repos/%s/%s/git/ref/heads/%s' % (owner, repo, branch), token)
    if not ref or not ref.get('object'):
        return {}, None
    commit_sha = ref['object']['sha']
    commit = api('/repos/%s/%s/git/commits/%s' % (owner, repo, commit_sha), token)
    tree_sha = commit['tree']['sha']
    tree = api('/repos/%s/%s/git/trees/%s?recursive=1' % (owner, repo, tree_sha), token)
    mapping = {}
    for item in tree.get('tree', []):
        if item['type'] == 'blob':
            mapping[item['path']] = item['sha']
    return mapping, commit_sha


def upload(owner, repo, token, rel, sha):
    full = os.path.join(REPO_ROOT, rel.replace('/', os.sep))
    with open(full, 'rb') as fh:
        raw = fh.read()
    blob = api('/repos/%s/%s/git/blobs' % (owner, repo), token, 'POST', {
        'content': base64.b64encode(raw).decode('ascii'),
        'encoding': 'base64',
    })
    return blob['sha']


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('token')
    ap.add_argument('--owner', default='wangshui051026')
    ap.add_argument('--repo', default='yunshan-takeaway')
    ap.add_argument('--branch', default='master')
    args = ap.parse_args()
    token, owner, repo, branch = args.token, args.owner, args.repo, args.branch

    info = api('/repos/%s/%s' % (owner, repo), token)
    if info is None:
        die('仓库不存在')
    print('仓库: %s' % info['html_url'])

    remote, parent = remote_tree(owner, repo, token, branch)
    print('远端已有 blob: %d 个；parent=%s' % (len(remote), (parent or 'none')[:7]))

    files = local_files()
    print('本地文件: %d 个' % len(files))

    changed = [(rel, sha) for rel, sha in files if remote.get(rel) != sha]
    print('需要上传: %d 个' % len(changed))

    # 逐个上传（串行 + 已有的退避重试，避免再次触发限流）
    uploaded = {}
    for i, (rel, sha) in enumerate(changed, 1):
        uploaded[rel] = upload(owner, repo, token, rel, sha)
        if i % 10 == 0 or i == len(changed):
            print('  %d/%d' % (i, len(changed)))

    # 用 base_tree 增量提交：只给「上传过的」条目，GitHub 基于 base_tree 合并。
    #
    # 为什么不用「整棵 tree」：669 项的全量 tree 在 GitHub 上会 422
    # （input was too large to process）—— 项目变大后这条路走不通了。
    # base_tree + 变更条目只需要几个 item，稳定得多。
    base_tree_sha = None
    if parent:
        base_tree_sha = api('/repos/%s/%s/git/commits/%s' % (owner, repo, parent), token)['tree']['sha']
    tree_items = []
    for rel, _sha in files:
        if rel not in uploaded:
            continue
        full = os.path.join(REPO_ROOT, rel.replace('/', os.sep))
        tree_items.append({
            'path': rel,
            'mode': '100755' if os.access(full, os.X_OK) else '100644',
            'type': 'blob',
            'sha': uploaded[rel],
        })

    print('创建 tree（%d 项，base_tree 增量）…' % len(tree_items))
    tree_payload = {'tree': tree_items}
    if base_tree_sha:
        tree_payload['base_tree'] = base_tree_sha
    tree = api('/repos/%s/%s/git/trees' % (owner, repo), token, 'POST', tree_payload)

    msg = git('log', '-1', '--pretty=%B').decode('utf-8', 'replace').strip()
    payload = {'message': msg, 'tree': tree['sha']}
    if parent:
        payload['parents'] = [parent]

    print('创建 commit…')
    commit = api('/repos/%s/%s/git/commits' % (owner, repo), token, 'POST', payload)

    if parent:
        api('/repos/%s/%s/git/refs/heads/%s' % (owner, repo, branch), token, 'PATCH',
            {'sha': commit['sha'], 'force': True})
    else:
        api('/repos/%s/%s/git/refs' % (owner, repo), token, 'POST',
            {'ref': 'refs/heads/' + branch, 'sha': commit['sha']})

    print('\n完成 → %s/commit/%s' % (info['html_url'], commit['sha']))


if __name__ == '__main__':
    main()
