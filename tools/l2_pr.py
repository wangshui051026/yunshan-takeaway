#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
走一次 L2 交叉评审的 PR（单人项目版）。

本地 git 与远端是两套 commit 对象（远端由 push_incremental.py 走 API 生成，
哈希与本地不同），所以用纯 API 完成：建分支 ref → 传 blob → 建 tree →
建 commit → 更新 ref → 开 PR → 合并 PR。

用法：python tools/l2_pr.py <token>
"""
import base64
import io
import json
import os
import sys
import urllib.error
import urllib.request

TOKEN = sys.argv[1] if len(sys.argv) > 1 else ''
REPO = 'wangshui051026/yunshan-takeaway'
BASE = 'https://api.github.com'
ROOT = r'D:/xxxxxxxxxxxxxxxxxx/yunshan-takeaway'
BRANCH = 'review/w15-base-package-rules'
PR_TITLE = 'L2 交叉评审：补基础包规约与单人项目 L2 流程'
PR_BODY = '''## L2 交叉评审（单人项目）

流程见 `docs/L2交叉评审流程.md`。本次按其五步执行：分支 → 改动 → PR → 审查记录 → 合并。

### 1. 改动范围

- `yunshan-backend/src/main/java/com/yunshan/common/AGENTS.md`（新增）
- `yunshan-backend/src/main/java/com/yunshan/payment/AGENTS.md`（新增）
- `yunshan-backend/src/main/java/com/yunshan/websocket/AGENTS.md`（新增）
- `yunshan-backend/AGENTS.md`（目录树补 constant/vo、加 9 份包级规约索引）
- `AGENTS.md`（根级索引补 3 个基础包）
- `docs/L2交叉评审流程.md`（新增，定义单人项目怎么走 L2）
- `review/records/2026-12-27-w15-base-package-review.md`（本次评审记录）

### 2. L1 自查结论

- `mvn -o test`：262 例，Fail 0 / Err 0（本次只加规约文件，不改代码）
- `python tools/check_api_contract.py`：0 处不一致
- 加载清单：`release.md`（22 项）、`backend.md`（24 项，N/A 为主）

### 3. 审查者视角的三个问题

- **最可能坏在哪**：`common/AGENTS.md` 里写的「唯一入口」纪律如果与实际代码不符，
  会误导后续 AI 代理。已逐文件核对 16 个文件的职责与行数后再写。
- **有没有越界功能**：无。本次只补规约与流程文档，不动任何生产代码。
- **有没有绕过既有设施**：无。L2 流程复用 `review/AGENTS.md` 已定义的
  L1/L2/L3 三层与四级结论（PASS/N/A/FAIL），没有另立一套。

### 4. 加载的评审清单

见评审记录第二节。PASS / N/A / FAIL 统计在记录里。

---
*本 PR 是 L2 交叉评审的载体，合并后记录里会补上 PR 编号与合并 commit。*
'''


def api(path, method='GET', body=None):
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(BASE + path, data=data, method=method)
    req.add_header('Authorization', 'token ' + TOKEN)
    req.add_header('Accept', 'application/vnd.github+json')
    req.add_header('Content-Type', 'application/json')
    try:
        with urllib.request.urlopen(req, timeout=45) as r:
            return json.load(r)
    except urllib.error.HTTPError as e:
        print('HTTP %s on %s: %s' % (e.code, path, e.read().decode('utf-8', 'replace')[:300]))
        raise


def blob(path):
    """上传本地文件为 blob，返回 sha。"""
    with open(path, 'rb') as f:
        raw = f.read()
    r = api('/repos/%s/git/blobs' % REPO, 'POST',
            {'content': base64.b64encode(raw).decode(), 'encoding': 'base64'})
    return r['sha']


def main():
    # 0. 远端 master
    ref = api('/repos/%s/git/refs/heads/master' % REPO)
    master_sha = ref['object']['sha']
    commit = api('/repos/%s/git/commits/%s' % (REPO, master_sha))
    base_tree = commit['tree']['sha']
    print('master:', master_sha[:7], 'tree:', base_tree[:7])

    # 1. 建分支 ref（先删同名旧分支，保证可重跑）
    try:
        api('/repos/%s/git/refs/heads/%s' % (REPO, BRANCH), 'DELETE')
        print('deleted old branch')
    except Exception:
        pass
    r = api('/repos/%s/git/refs' % REPO, 'POST',
            {'ref': 'refs/heads/' + BRANCH, 'sha': master_sha})
    print('branch created:', BRANCH, r['object']['sha'][:7])

    # 2. 本次要改动的文件（全部走 blob）
    files = [
        'AGENTS.md',
        'yunshan-backend/AGENTS.md',
        'docs/L2交叉评审流程.md',
        'yunshan-backend/src/main/java/com/yunshan/common/AGENTS.md',
        'yunshan-backend/src/main/java/com/yunshan/payment/AGENTS.md',
        'yunshan-backend/src/main/java/com/yunshan/websocket/AGENTS.md',
        'review/records/2026-12-27-w15-base-package-review.md',
        'review/records/README.md',
    ]
    tree_items = []
    for rel in files:
        p = os.path.join(ROOT, rel.replace('/', '\\'))
        if not os.path.exists(p):
            print('MISSING:', rel)
            continue
        tree_items.append({
            'path': rel, 'mode': '100644', 'type': 'blob',
            'sha': blob(p),
        })
        print('  blob:', rel)
    print('tree items:', len(tree_items))

    # 3. 建 tree（基于 master tree，覆盖同名路径）
    tree = api('/repos/%s/git/trees' % REPO, 'POST',
               {'base_tree': base_tree, 'tree': tree_items})
    print('tree:', tree['sha'][:7])

    # 4. 建 commit
    c = api('/repos/%s/git/commits' % REPO, 'POST', {
        'message': 'docs(agents): 补 common/payment/websocket 包级规约与 L2 交叉评审流程\n\n'
                   '按 W15 优化建议补 AI 代理模块级规约盲区：\n'
                   '- 三个基础包各有独立 AGENTS.md，后端 AGENTS.md 增设 9 份包级索引\n'
                   '- 定义单人项目的 L2 交叉评审流程（分支 → PR → 记录 → 合并）\n'
                   '- 新增 L2 评审记录与索引条目\n\n'
                   '本次只补规约与流程文档，不动生产代码。',
        'tree': tree['sha'],
        'parents': [master_sha],
    })
    print('commit:', c['sha'][:7])

    # 5. 更新分支 ref
    api('/repos/%s/git/refs/heads/%s' % (REPO, BRANCH), 'PATCH',
        {'sha': c['sha'], 'force': True})
    print('branch updated to', c['sha'][:7])

    # 6. 开 PR
    pr = api('/repos/%s/pulls' % REPO, 'POST', {
        'title': PR_TITLE, 'head': BRANCH, 'base': 'master', 'body': PR_BODY,
    })
    print('PR #%d: %s' % (pr['number'], pr['html_url']))
    return pr['number']


if __name__ == '__main__':
    print('PR_NUMBER=%d' % main())
