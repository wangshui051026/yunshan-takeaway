#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
把文件内容渲染成 HTML 截图，用于作业/文档配图。

**为什么需要这个**：`tools/ui_shot.js` 只能截 Web 页面（要 URL + token），
但实验报告要的是「skill.md 长什么样」「目录结构长什么样」这类**代码内容**截图。
没有现成工具，就用 HTML + 无头 Chrome 合成一张。

用法：
    python tools/code_shot.py --out out.png --title "verify-change/SKILL.md" \
        --file .codebuddy/skills/verify-change/SKILL.md [--max-lines 60]
    python tools/code_shot.py --out tree.png --title "目录结构" --tree .codebuddy/skills
"""

import argparse
import html
import os
import subprocess
import sys
import tempfile

CHROME = r'C:\Program Files\Google\Chrome\Application\chrome.exe'


def render_tree(root):
    """生成目录树文本。"""
    lines = []

    def walk(d, prefix=''):
        try:
            items = sorted(
                [x for x in os.listdir(d) if not x.startswith('.') or x == '.codebuddy'],
                key=lambda x: (not os.path.isdir(os.path.join(d, x)), x))
        except OSError:
            return
        for i, name in enumerate(items):
            full = os.path.join(d, name)
            last = i == len(items) - 1
            branch = '└── ' if last else '├── '
            lines.append(prefix + branch + name + ('/' if os.path.isdir(full) else ''))
            if os.path.isdir(full):
                walk(full, prefix + ('    ' if last else '│   '))

    lines.append(os.path.basename(root.rstrip('/\\')) + '/')
    walk(root)
    return '\n'.join(lines)


def build_html(title, body, language='text'):
    return """<!DOCTYPE html>
<html lang="zh-CN"><head><meta charset="utf-8">
<style>
  * { box-sizing: border-box; }
  body {
    margin: 0; padding: 28px 32px; background: #f6f2ea;
    font-family: "Segoe UI", "Microsoft YaHei", sans-serif;
  }
  .win {
    background: #1b1712; border-radius: 14px; overflow: hidden;
    box-shadow: 0 20px 50px -20px rgba(20,17,14,.6);
  }
  .bar {
    display: flex; align-items: center; gap: 10px;
    padding: 12px 18px; background: #272119;
  }
  .dots { display: flex; gap: 7px; }
  .dots i { width: 11px; height: 11px; border-radius: 50%; display: block; }
  .dots i:nth-child(1) { background: #e8836b; }
  .dots i:nth-child(2) { background: #e8c47a; }
  .dots i:nth-child(3) { background: #8fd4a8; }
  .title {
    color: #d8cfc1; font-size: 14px; letter-spacing: .01em;
    font-family: Consolas, "Cascadia Mono", monospace;
  }
  pre {
    margin: 0; padding: 20px 22px 22px;
    color: #e8e0d2; background: #1b1712;
    font-family: Consolas, "Cascadia Mono", monospace;
    font-size: __FS__px; line-height: 1.55;
    white-space: pre-wrap; word-break: break-word;
  }
  .k { color: #e8c47a; }        /* 关键词 / 标题行 */
  .s { color: #8fd4a8; }        /* 字符串 / 注释 */
  .c { color: #8c8175; }        /* 注释 */
  .d { color: #e8836b; }        /* 断言 / 强调 */
  .n { color: #b4a99b; }
</style></head>
<body>
<div class="win">
  <div class="bar">
    <div class="dots"><i></i><i></i><i></i></div>
    <span class="title">__TITLE__</span>
  </div>
  <pre>__BODY__</pre>
</div>
</body></html>""".replace('__TITLE__', html.escape(title)).replace('__BODY__', body).replace('__FS__', '14')


def highlight(text):
    """极简高亮：注释、frontmatter 键、标题、引号内字符串。"""
    out = []
    for line in text.split('\n'):
        e = html.escape(line)
        st = line.strip()
        if st.startswith('#') or st.startswith('---'):
            out.append('<span class="k">%s</span>' % e)
        elif line.lstrip().startswith('//') or st.startswith('# '):
            out.append('<span class="c">%s</span>' % e)
        else:
            import re
            e = re.sub(r'(&quot;[^&]*?&quot;)', r'<span class="s">\1</span>', e)
            out.append(e)
    return '\n'.join(out)


def shot(html_path, out_png, width=1180, height=860):
    d = os.path.dirname(os.path.abspath(out_png))
    if d:
        os.makedirs(d, exist_ok=True)
    cmd = [CHROME, '--headless=new', '--disable-gpu', '--hide-scrollbars',
           '--no-sandbox', '--force-device-scale-factor=2',
           '--window-size=%d,%d' % (width, height),
           '--screenshot=' + os.path.abspath(out_png),
           'file:///' + html_path.replace('\\', '/')]
    r = subprocess.run(cmd, capture_output=True, text=True, timeout=90)
    return r.returncode == 0 and os.path.exists(out_png)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--out', required=True)
    ap.add_argument('--title', default='')
    ap.add_argument('--file', default='')
    ap.add_argument('--tree', default='')
    ap.add_argument('--max-lines', type=int, default=0)
    ap.add_argument('--width', type=int, default=1180)
    ap.add_argument('--height', type=int, default=860)
    ap.add_argument('--raw', action='store_true', help='不套窗口边框，直接纯文本')
    a = ap.parse_args()

    if a.tree:
        text = render_tree(a.tree)
        title = a.title or '目录结构'
    elif a.file:
        with open(a.file, encoding='utf-8') as f:
            text = f.read()
        if a.max_lines and len(text.split('\n')) > a.max_lines:
            text = '\n'.join(text.split('\n')[:a.max_lines]) + '\n…'
        title = a.title or os.path.basename(a.file)
    else:
        print('需要 --file 或 --tree')
        return 2

    page = build_html(title, highlight(text))
    tmp = tempfile.NamedTemporaryFile('w', suffix='.html', delete=False, encoding='utf-8')
    tmp.write(page)
    tmp.close()

    ok = shot(tmp.name, a.out, a.width, a.height)
    os.unlink(tmp.name)
    print(('saved ' if ok else 'FAILED ') + a.out)
    return 0 if ok else 1


if __name__ == '__main__':
    sys.exit(main())
