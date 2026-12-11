#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
前后端字段/路径一致性检查（W14）

**为什么有这个工具**：这个项目在 W12 和 W14 两次因为「凭语义猜字段名」翻车：

    W12 验收：riderOnline→onlineRiders、payMethodText→methodName、
             weekdayText→weekdayName、categoryName→name（4 处）
    W14 补后台页：memberCount→totalMembers、pointsBalance→totalPoints、
             pointsEarned→pointsIssuedThisMonth、riderName→name、
             doneCount→todayOrders（5 处）

两次的共同点：**编译通过、构建通过、单元测试全绿，页面上却是 0 或空白**。
人的肉眼很难发现，因为字段名"看起来就该叫这个"。

**为什么不写进文档了事**：已经写进 AGENTS.md 两次了，还是照犯。
能自动发现的东西不该靠记忆。

这个脚本做两件事：
  1. 路径检查：前端 api 里每个 `.get/.post` 的路径，能否在后端映射里找到
  2. 字段检查：前端页面 `data.xxx` 里的字段名，是否出现在后端某个 VO

用法：
    python tools/check_api_contract.py
    python tools/check_api_contract.py --verbose

退出码 0 = 无问题，1 = 有问题（可直接接 CI）。
"""

import io
import os
import re
import sys
import glob

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

# 前端根目录 → 后端 controller 包（用于路径检查时的受众校验）
FRONTENDS = {
    'yunshan-miniprogram/utils/api.js': 'user',
    'yunshan-shop-web/src/api': 'shop',
    'yunshan-admin-web/src/api': 'admin',
}

# 字段白名单：这些是前端自己的状态，不是后端字段
FRONTEND_OWN = {
    # 分页/加载状态
    'page', 'pageSize', 'loading', 'loadingMore', 'noMore', 'total', 'list', 'items',
    'cursor', 'nextCursor', 'hasMore', 'error', 'msg', 'message',
    # 常见 UI 状态
    'tab', 'type', 'visible', 'show', 'dialog', 'expanded', 'selected',
    # 格式化后的展示字段（页面自己拼的）
    'timeText', 'statusText', 'typeText', 'priceText', 'moneyText', 'percent',
    'kpis', 'alerts', 'rows', 'columns', 'options', 'summary',
    # 模板里常见的「对象/数组自身属性」与页面自拼的展示字段
    'length', 'hint', 'badge', 'prefix', 'tick', 'text', 'order',
    'lastDay', 'used', 'issued',
    # weekdayText 来自后端 Map 里的键，不是 VO 字段（FinanceReportService
    # 用 LinkedHashMap 拼的），静态扫描看不到 —— 这一条是确认过的
    'weekdayText',
}


def read(path):
    with io.open(path, encoding='utf-8') as f:
        return f.read()


def collect_backend_paths():
    """收集所有 controller 的 (method, fullPath, controllerFile)。"""
    out = []
    pattern = os.path.join(ROOT, 'yunshan-backend/src/main/java/com/yunshan/**/controller/*.java')
    for f in glob.glob(pattern, recursive=True):
        s = read(f)
        m = re.search(r'@RequestMapping\("([^"]+)"\)', s)
        if not m:
            continue
        base = m.group(1)
        for mm in re.finditer(r'@(Get|Post|Put|Delete)Mapping(?:\("([^"]*)"\))?', s):
            sub = mm.group(2) or ''
            out.append((mm.group(1).upper(), base + sub, os.path.basename(f)))
    return out


def collect_backend_fields():
    """收集所有 DTO/VO 的字段名（含嵌套类）。"""
    fields = set()
    for kind in ('vo', 'dto', 'entity'):
        pattern = os.path.join(ROOT, 'yunshan-backend/src/main/java/com/yunshan/**/%s/*.java' % kind)
        for f in glob.glob(pattern, recursive=True):
            s = read(f)
            for m in re.finditer(r'private\s+[\w<>,\[\]\.\s]+?\s+(\w+)\s*[;=]', s):
                fields.add(m.group(1))
    return fields


def collect_frontend_calls():
    """收集前端所有接口调用：[(file, method, path)]。"""
    out = []
    for entry, audience in FRONTENDS.items():
        full = os.path.join(ROOT, entry)
        files = [full] if full.endswith('.js') else glob.glob(os.path.join(full, '*.js'))
        for f in files:
            if not os.path.exists(f):
                continue
            s = read(f)
            for m in re.finditer(r"\.(get|post|put|delete)\(\s*[`'\"]([^`'\"]+)", s):
                out.append((os.path.basename(f), m.group(1).upper(), m.group(2), audience))
    return out


def normalize(p):
    p = re.sub(r'\?.*$', '', p)
    p = re.sub(r'\$\{[^}]*\}', '{X}', p)
    return p


def path_matches(path, backend):
    """前端路径（不含 /api 前缀）能否匹配某个后端映射。"""
    p = '/api' + normalize(path)
    sp = p.strip('/').split('/')
    for _, patron, _ in backend:
        bp = re.sub(r'\{[^}]*\}', '{X}', patron)
        sb = bp.strip('/').split('/')
        if len(sp) != len(sb):
            continue
        if all(a == b or b == '{X}' for a, b in zip(sp, sb)):
            return True
    return False


def audience_ok(path, audience):
    """
    路径前缀与前端所属端是否匹配。
    顾客端只能调 /api/user/**，商家端 /api/shop/**，后台 /api/admin/**。
    三端令牌不通用，串了就是 401。
    """
    p = '/api' + normalize(path)
    expected = '/api/%s/' % audience
    return p.startswith(expected)


def collect_frontend_own_fields():
    """
    收集前端页面自己定义的 data 字段名。
    这些不该拿去和后端比对 —— 它们是页面状态，不是接口字段。
    """
    own = set()
    pattern = os.path.join(ROOT, 'yunshan-*/src/views/*.vue')
    for f in glob.glob(pattern):
        s = read(f)
        m = re.search(r'data\s*\(\)\s*\{(.*?)\n    \},', s, re.S) or \
            re.search(r'data\s*:\s*function\s*\(\)\s*\{(.*?)\n    \},', s, re.S)
        if not m:
            continue
        body = m.group(1)
        for mm in re.finditer(r'^\s*(\w+)\s*[:]', body, re.M):
            own.add(mm.group(1))
    return own


def main():
    verbose = '--verbose' in sys.argv

    backend_paths = collect_backend_paths()
    backend_fields = collect_backend_fields()
    calls = collect_frontend_calls()
    own_fields = collect_frontend_own_fields()

    problems = []

    # ---------- 1. 路径检查 ----------
    for fname, method, path, audience in calls:
        if not path.startswith('/'):
            # 拼出来的路径（模板变量开头），跳过
            continue
        if not path_matches(path, backend_paths):
            problems.append(('PATH', fname, '%s %s' % (method, path), '后端找不到对应映射'))
        elif not audience_ok(path, audience):
            problems.append(('AUDIENCE', fname, '%s %s' % (method, path),
                             '这个端点应该调 /api/%s/** 下的接口' % audience))

    # ---------- 2. 字段检查 ----------
    # 从模板里抠 {{ x.field }} 与 x.field 形式的访问
    known = backend_fields | FRONTEND_OWN | own_fields
    vue_files = glob.glob(os.path.join(ROOT, 'yunshan-*/src/views/*.vue'))
    for f in vue_files:
        s = read(f)
        used = set(re.findall(r'\{\{\s*\w+\.(\w+)', s))
        # 只检查「看起来像业务字段」的：不含大写开头（组件属性）与下划线
        for name in used:
            if name in known:
                continue
            if not re.match(r'^[a-z][a-zA-Z0-9]*$', name):
                continue
            # 排除明显是本地计算属性/短名的
            if len(name) <= 3:
                continue
            problems.append(('FIELD', os.path.basename(f), name, '后端 VO/DTO 里找不到这个字段'))

    # ---------- 输出 ----------
    print('后端映射: %d 条' % len(backend_paths))
    print('后端字段: %d 个' % len(backend_fields))
    print('前端调用: %d 处' % len(calls))
    print()

    if not problems:
        print('=== 结果：0 处不一致 ===')
        return 0

    by_kind = {}
    for kind, f, what, why in problems:
        by_kind.setdefault(kind, []).append((f, what, why))

    for kind, items in by_kind.items():
        label = {'PATH': '路径不匹配', 'AUDIENCE': '跨端调用', 'FIELD': '字段疑似不存在'}[kind]
        print('=== %s（%d 处）===' % (label, len(items)))
        for f, what, why in items:
            print('  %-24s %-36s %s' % (f, what, why))
        print()

    print('=== 结果：%d 处需要确认 ===' % len(problems))
    print()
    print('提示：FIELD 类是启发式检查（不懂语义），可能误报。')
    print('     确认后如果确实是页面自己的字段，加进脚本的 FRONTEND_OWN。')
    print('     PATH/AUDIENCE 类没有误报空间，必须修。')
    return 1


if __name__ == '__main__':
    sys.exit(main())
