#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""
把当前仓库按 git 索引推送到 GitHub（只用 Contents API，不依赖 git 的 SSL 栈）。

为什么要这个脚本：这台机器的 git 只编了 schannel，访问 GitHub 会
`schannel: server closed abruptly`，且没有 openssl 后端可用。走 HTTP API 能绕开。

用法：
    python tools/push_to_github.py <TOKEN> [--owner NAME] [--repo NAME] [--branch master]

token 权限要求：Administration: Read and write（建仓）+ Contents: Read and write（推文件）。
用 fine-grained PAT 时，Repository access 选 All repositories。

行为：
  1. 仓库不存在就先建（public，不 autoInit）
  2. 拿当前分支 HEAD 的 tree（git ls-files 的顺序）
  3. 用 Git Data API 一次性提交整棵树（不是逐文件 commit，避免 359 次请求）
  4. 成功后打印仓库链接

只在 Python 3 标准库上运行。
"""
import base64
import json
import os
import subprocess
import sys
import urllib.error
import urllib.request

API = 'https://api.github.com'


def die(msg):
    print('ERROR: ' + msg)
    sys.exit(1)


def api(path, token, method='GET', payload=None):
    url = path if path.startswith('http') else API + path
    data = json.dumps(payload).encode('utf-8') if payload is not None else None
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
        if e.code == 404:
            return None
        die('%s %s -> HTTP %d\n%s' % (method, path, e.code, detail[:800]))
    except urllib.error.URLError as e:
        die('网络不通：%s\n如果是 SSL 问题，改用带 --insecure 的环境或换网络。' % e)


def git(*args):
    out = subprocess.check_output(['git'] + list(args), cwd=REPO_ROOT)
    return out.decode('utf-8', 'replace')


def main():
    args = [a for a in sys.argv[1:] if not a.startswith('--')]
    flags = [a for a in sys.argv[1:] if a.startswith('--')]
    if not args:
        die('用法: python tools/push_to_github.py <TOKEN> [--owner NAME] [--repo NAME] [--branch master]')

    token = args[0]
    owner = flag_value(flags, '--owner') or 'wangshui051026'
    repo = flag_value(flags, '--repo') or 'yunshan-takeaway'
    branch = flag_value(flags, '--branch') or 'master'

    print('仓库: %s/%s  分支: %s' % (owner, repo, branch))

    # 1. 仓库存在吗
    existing = api('/repos/%s/%s' % (owner, repo), token)
    if existing is None:
        print('仓库不存在，创建中…')
        created = api('/user/repos', token, 'POST', {
            'name': repo,
            'description': '云膳外卖 · 在线外卖点餐平台（Spring Boot + Vue2 双端 + 微信小程序）',
            'private': False,
            'auto_init': False,
        })
        print('已创建: %s' % created['html_url'])
    else:
        print('仓库已存在: %s' % existing['html_url'])

    # 2. 读工作区文件（按 git 索引，排除 .git）
    print('读取 git 索引…')
    files = [f for f in git('ls-files').splitlines() if f.strip()]
    print('待上传文件: %d 个' % len(files))

    # 3. 建 blobs（Git Data API 一次 commit 整棵树）
    print('上传 blob…')
    tree_items = []
    for i, rel in enumerate(files, 1):
        full = os.path.join(REPO_ROOT, rel.replace('/', os.sep))
        if not os.path.isfile(full):
            print('  跳过（已删除）: %s' % rel)
            continue
        with open(full, 'rb') as fh:
            raw = fh.read()
        # 大文件走 base64；小文件也一样，统一简单
        blob = api('/repos/%s/%s/git/blobs' % (owner, repo), token, 'POST', {
            'content': base64.b64encode(raw).decode('ascii'),
            'encoding': 'base64',
        })
        tree_items.append({
            'path': rel,
            'mode': '100755' if os.access(full, os.X_OK) else '100644',
            'type': 'blob',
            'sha': blob['sha'],
        })
        if i % 25 == 0 or i == len(files):
            print('  %d/%d' % (i, len(files)))

    # 4. 建 tree
    print('创建 tree…')
    tree = api('/repos/%s/%s/git/trees' % (owner, repo), token, 'POST', {
        'tree': tree_items,
    })

    # 5. commit message 用最后一条 git log
    msg = git('log', '-1', '--pretty=%B').strip() or 'chore: 上传云膳外卖项目'

    # 6. 是否已有这个分支（决定要不要 parent）
    payload = {
        'message': msg,
        'tree': tree['sha'],
        'parents': [],
    }
    ref = api('/repos/%s/%s/git/ref/heads/%s' % (owner, repo, branch), token)
    if ref and ref.get('object'):
        payload['parents'] = [ref['object']['sha']]
        print('基于已有分支追加提交')

    print('创建 commit…')
    commit = api('/repos/%s/%s/git/commits' % (owner, repo), token, 'POST', payload)

    # 7. 更新/创建 ref
    if ref:
        api('/repos/%s/%s/git/refs/heads/%s' % (owner, repo, branch), token, 'PATCH', {
            'sha': commit['sha'],
            'force': True,
        })
    else:
        api('/repos/%s/%s/git/refs' % (owner, repo), token, 'POST', {
            'ref': 'refs/heads/' + branch,
            'sha': commit['sha'],
        })

    print()
    print('完成 → https://github.com/%s/%s' % (owner, repo))


def flag_value(flags, name):
    for i, f in enumerate(flags):
        if f == name and i + 1 < len(flags):
            return flags[i + 1]
        if f.startswith(name + '='):
            return f.split('=', 1)[1]
    return None


REPO_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

if __name__ == '__main__':
    main()
