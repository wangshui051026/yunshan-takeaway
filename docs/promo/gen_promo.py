# -*- coding: utf-8 -*-
"""
生成四张项目宣传图：浅色/深色 × 横版 16:9 / 竖版 3:4。

用法：
    python docs/promo/gen_promo.py

产物（同目录）：
    promo-light-landscape.png   1600×900  → 2x = 3200×1800
    promo-dark-landscape.png
    promo-light-portrait.png    1200×1600 → 2x = 2400×3200
    promo-dark-portrait.png
    以及同名 .html 源，改内容后重跑即可。
"""
import os
import subprocess
import sys

CHROME = r'C:\Program Files\Google\Chrome\Application\chrome.exe'
HERE = os.path.dirname(os.path.abspath(__file__))
SHOT = '../screenshots'

# ---------------------------------------------------------------------------
# 主题变量
# ---------------------------------------------------------------------------
LIGHT = """
  --bg: #faf7f2;
  --bg2: #f3ede4;
  --ink: #14110e;
  --ink2: #3a332c;
  --ink3: #6e6459;
  --ink4: #8c8175;
  --line: #e8ded0;
  --line2: #efe8dd;
  --surface: #ffffff;
  --accent: #c8452b;
  --accent2: #dc6248;
  --accent-soft: #f8e4dc;
  --glow: rgba(200, 69, 43, .16);
  --grid: rgba(20, 17, 14, .045);
  --shadow: 0 24px 60px -26px rgba(20, 17, 14, .5);
  --shot-border: rgba(20, 17, 14, .08);
"""

DARK = """
  --bg: #0f0c09;
  --bg2: #1a1510;
  --ink: #f6f1e8;
  --ink2: #d8cfc1;
  --ink3: #a89d8d;
  --ink4: #7d7466;
  --line: rgba(255, 255, 255, .12);
  --line2: rgba(255, 255, 255, .08);
  --surface: #1b1712;
  --accent: #e8836b;
  --accent2: #c8452b;
  --accent-soft: rgba(200, 69, 43, .16);
  --glow: rgba(200, 69, 43, .28);
  --grid: rgba(255, 255, 255, .05);
  --shadow: 0 30px 70px -24px rgba(0, 0, 0, .8);
  --shot-border: rgba(255, 255, 255, .14);
"""

# ---------------------------------------------------------------------------
# 公共样式（两版共用）
# ---------------------------------------------------------------------------
BASE_CSS = """
  * { margin: 0; padding: 0; box-sizing: border-box; }
  html, body { overflow: hidden; }
  body {
    font-family: "Microsoft YaHei", "PingFang SC", "Noto Sans SC", sans-serif;
    background: var(--bg);
    color: var(--ink);
    -webkit-font-smoothing: antialiased;
  }
  .stage { position: relative; width: 100%; height: 100%; overflow: hidden; }

  /* 科技风：细网格 + 双光晕 + 顶部亮线 */
  .grid-bg {
    position: absolute; inset: 0; pointer-events: none;
    background-image:
      linear-gradient(var(--grid) 1px, transparent 1px),
      linear-gradient(90deg, var(--grid) 1px, transparent 1px);
    background-size: 44px 44px;
    -webkit-mask-image: radial-gradient(ellipse 92% 78% at 50% 40%, #000 40%, transparent 100%);
            mask-image: radial-gradient(ellipse 92% 78% at 50% 40%, #000 40%, transparent 100%);
  }
  .glow { position: absolute; border-radius: 50%; pointer-events: none; filter: blur(2px); }
  .glow-a { background: radial-gradient(circle, var(--glow), transparent 68%); }
  .glow-b { background: radial-gradient(circle, var(--glow), transparent 72%); opacity: .6; }

  /* 顶部亮线 */
  .topline {
    position: absolute; left: 0; right: 0; top: 0; height: 3px;
    background: linear-gradient(90deg, transparent, var(--accent), var(--accent2), transparent);
    opacity: .85;
  }

  /* 通用文字 */
  .kicker {
    font-size: 12.5px; letter-spacing: .28em; color: var(--accent);
    font-weight: 700; text-transform: uppercase;
  }
  .latin { font-size: 13px; letter-spacing: .32em; color: var(--ink4); }

  /* 技术栈 chips */
  .stack { display: flex; flex-wrap: wrap; gap: 8px; list-style: none; }
  .stack li {
    padding: 6px 13px; border-radius: 999px;
    border: 1px solid var(--line);
    background: var(--surface);
    color: var(--ink2);
    font-size: 12.5px; line-height: 1;
    letter-spacing: .01em;
    white-space: nowrap;
  }
  .stack li b { color: var(--ink); font-weight: 600; }

  /* 顶部栏 */
  header {
    position: absolute; left: 0; right: 0; top: 0;
    display: flex; align-items: center; justify-content: space-between;
    z-index: 5;
  }
  .brand { display: flex; align-items: center; gap: 14px; }
  .logo {
    display: flex; align-items: center; justify-content: center;
    background: var(--accent);
    color: #fff;
    font-weight: 700;
    border-radius: 12px;
  }
  .school { font-weight: 600; }
  .school-en { color: var(--ink4); letter-spacing: .08em; }
  .ribbon {
    border: 1px solid var(--accent);
    color: var(--accent);
    border-radius: 999px;
    font-weight: 600;
    letter-spacing: .06em;
    white-space: nowrap;
  }

  /* 截图卡片 */
  .shot {
    position: absolute;
    border-radius: 14px; overflow: hidden;
    background: var(--surface);
    box-shadow: var(--shadow);
    border: 1px solid var(--shot-border);
  }
  .shot img { display: block; width: 100%; }
  .shot .cap {
    position: absolute; left: 10px; bottom: 10px;
    padding: 4px 10px; border-radius: 999px;
    background: rgba(15, 12, 9, .72);
    color: #f6f1e8; font-size: 11px; letter-spacing: .04em;
    backdrop-filter: blur(4px);
  }
  .phone {
    border-radius: 22px; overflow: hidden;
    border: 0;
  }
  .phone img { display: block; width: 100%; height: 100%; object-fit: cover; object-position: top; }
  .phone::after {
    content: ''; position: absolute; inset: 0;
    border-radius: 22px;
    border: 1px solid var(--shot-border);
    pointer-events: none;
  }

  /* 指标条 */
  .metrics { display: flex; }
  .metrics b { font-variant-numeric: tabular-nums; display: block; }
  .metrics span { color: var(--ink4); }
  .footer-note { color: var(--ink4); }
"""

# ---------------------------------------------------------------------------
# 横版 1600×900
# ---------------------------------------------------------------------------
LANDSCAPE_CSS = """
  html, body { width: 1600px; height: 900px; }
  .glow-a { width: 760px; height: 760px; right: -220px; top: -260px; }
  .glow-b { width: 560px; height: 560px; left: -260px; bottom: -300px; opacity: .5; }

  header { padding: 40px 64px 0; }
  .logo { width: 50px; height: 50px; font-size: 15px; letter-spacing: .02em; }
  .school { font-size: 17px; }
  .school-en { font-size: 10.5px; margin-top: 3px; }
  .ribbon { padding: 10px 22px; font-size: 13.5px; }

  main {
    position: absolute; left: 64px; right: 64px; top: 124px; bottom: 128px;
    display: flex; gap: 46px;
  }
  .left {
    width: 545px; flex: none;
    display: flex; flex-direction: column;
  }
  .left h1 {
    margin-top: 12px;
    font-size: 108px; font-weight: 800;
    line-height: 1.02; letter-spacing: .02em;
  }
  .left .latin { margin-top: 10px; }
  .lead {
    margin-top: 22px;
    font-size: 20px; color: var(--ink2); font-weight: 600;
    display: flex; align-items: center; gap: 10px; flex-wrap: wrap;
  }
  .lead i { width: 5px; height: 5px; border-radius: 50%; background: var(--accent); display: inline-block; }
  .desc { margin-top: 14px; font-size: 14px; line-height: 1.85; color: var(--ink3); }
  .stack { margin-top: 22px; }
  .author {
    margin-top: auto;
    display: flex; align-items: center; gap: 14px;
    padding-top: 16px;
    border-top: 1px solid var(--line);
    font-size: 14px; color: var(--ink2);
  }
  .author .label {
    color: var(--ink4); font-size: 12px; letter-spacing: .1em;
  }
  .author em { font-style: normal; color: var(--ink); font-weight: 600; }
  .author .sep { color: var(--line); }

  .right { flex: 1; position: relative; }
  .shot--main  { right: 0; top: 4px; width: 610px; }
  .shot--admin { left: 0; top: 318px; width: 468px; }
  .shot--phone { right: 4px; top: 372px; width: 150px; height: 292px; }

  footer {
    position: absolute; left: 64px; right: 64px; bottom: 26px;
    display: flex; align-items: flex-end; justify-content: space-between;
    padding-top: 14px; border-top: 1px solid var(--line);
  }
  .metrics { gap: 40px; align-items: flex-end; }
  .metrics div { }
  .metrics b { font-size: 24px; font-weight: 800; color: var(--ink); line-height: 1; }
  .metrics span { font-size: 11.5px; margin-top: 5px; display: block; letter-spacing: .04em; }
  .footer-note { font-size: 12.5px; letter-spacing: .04em; text-align: right; }
  .footer-note b { color: var(--accent); font-weight: 600; }
"""


def page_landscape(theme):
    return """<!DOCTYPE html>
<html lang="zh-CN"><head><meta charset="utf-8">
<style>
%(vars)s
%(base)s
%(layout)s
</style></head>
<body>
<div class="stage">
  <div class="grid-bg"></div>
  <div class="glow glow-a"></div>
  <div class="glow glow-b"></div>
  <div class="topline"></div>

  <header>
    <div class="brand">
      <div class="logo">云膳</div>
      <div>
        <div class="school">中国矿业大学徐海学院 · 计算机系</div>
        <div class="school-en">CHINA UNIVERSITY OF MINING AND TECHNOLOGY · XUHAI COLLEGE</div>
      </div>
    </div>
    <div class="ribbon">《软件工程课程设计》优秀项目展示</div>
  </header>

  <main>
    <section class="left">
      <div class="kicker">COURSE DESIGN · 2026</div>
      <h1>云膳外卖</h1>
      <div class="latin">YUNSHAN TAKEAWAY</div>

      <div class="lead">
        三端一体的在线外卖平台<i></i>全链路真实可跑
      </div>
      <p class="desc">
        顾客小程序点餐 → 商家端接单派送 → 后台端监管审计。
        后端单体 + 三个前端：模拟支付、WebSocket 实时来单、
        七态订单流转、优惠券与积分、库存沽清、骑手配送、财务对账，
        189 个接口全部打通。
      </p>

      <ul class="stack">
        <li><b>Spring Boot</b> 2.7.18</li>
        <li><b>JDK</b> 8</li>
        <li><b>MyBatis-Plus</b> 3.5.3</li>
        <li><b>MySQL</b> 8</li>
        <li><b>Redis</b> 5.0</li>
        <li><b>Vue</b> 2.6</li>
        <li><b>微信小程序</b></li>
        <li><b>WebSocket</b></li>
      </ul>

      <div class="author">
        <span class="label">项目作者</span>
        <span>计算机24-4班<em> · 王思瀚</em></span>
        <span class="sep">|</span>
        <span>学号 <em>2224052035</em></span>
      </div>
    </section>

    <section class="right">
      <div class="shot shot--main">
        <img src="%(shot)s/shop-orders-w7.png" alt="">
        <span class="cap">商家端 · 订单处理</span>
      </div>
      <div class="shot shot--admin">
        <img src="%(shot)s/admin-overview-w7.png" alt="">
        <span class="cap">后台端 · 运营总览</span>
      </div>
      <div class="shot phone shot--phone">
        <img src="%(shot)s/miniprogram-menu-w7.png" alt="">
      </div>
    </section>
  </main>

  <footer>
    <div class="metrics">
      <div><b>57,999</b><span>行主代码</span></div>
      <div><b>189</b><span>HTTP 接口</span></div>
      <div><b>262</b><span>自动化测试</span></div>
      <div><b>33</b><span>数据库表</span></div>
    </div>
    <div class="footer-note">
      2026 年 · <b>软件工程课程设计</b> · 中国矿业大学徐海学院计算机系
    </div>
  </footer>
</div>
</body></html>""" % {
        'vars': ':root {\n' + (DARK if theme == 'dark' else LIGHT) + '\n}',
        'base': BASE_CSS,
        'layout': LANDSCAPE_CSS,
        'shot': SHOT,
    }


# ---------------------------------------------------------------------------
# 竖版 1200×1600
# ---------------------------------------------------------------------------
PORTRAIT_CSS = """
  html, body { width: 1200px; height: 1600px; }
  .glow-a { width: 700px; height: 700px; right: -260px; top: -260px; }
  .glow-b { width: 600px; height: 600px; left: -280px; top: 560px; opacity: .5; }

  header { padding: 44px 60px 0; }
  .logo { width: 48px; height: 48px; font-size: 14px; }
  .school { font-size: 17px; }
  .school-en { font-size: 10px; margin-top: 3px; }
  .ribbon { padding: 9px 18px; font-size: 12.5px; }

  main {
    position: absolute; left: 60px; right: 60px; top: 148px; bottom: 118px;
    display: flex; flex-direction: column;
  }
  .head-block { flex: none; }
  .head-block .kicker { font-size: 12px; }
  .head-block h1 {
    margin-top: 10px;
    font-size: 104px; font-weight: 800; line-height: 1.04; letter-spacing: .02em;
  }
  .head-block .latin { margin-top: 8px; }
  .head-block .lead {
    margin-top: 16px; font-size: 20px; font-weight: 600; color: var(--ink2);
    display: flex; align-items: center; gap: 10px;
  }
  .head-block .lead i { width: 5px; height: 5px; border-radius: 50%; background: var(--accent); }
  .head-block .desc { margin-top: 12px; font-size: 14px; line-height: 1.8; color: var(--ink3); max-width: 900px; }

  .shots { position: relative; flex: 1; margin-top: 22px; min-height: 0; }
  .shot--main  { left: 0; top: 0; width: 100%; }
  .shot--admin { left: 0; bottom: 0; width: 640px; }
  .shot--phone { right: 0; bottom: 0; width: 190px; height: 400px; }

  .stack { margin-top: 22px; }
  .stack li { font-size: 12px; padding: 5px 11px; }

  .bottom {
    flex: none; margin-top: 18px;
    display: flex; align-items: flex-end; justify-content: space-between;
    padding-top: 16px; border-top: 1px solid var(--line);
  }
  .author { display: flex; align-items: center; gap: 14px; font-size: 14.5px; color: var(--ink2); }
  .author .label { color: var(--ink4); font-size: 12px; letter-spacing: .1em; }
  .author em { font-style: normal; color: var(--ink); font-weight: 600; }
  .author .sep { color: var(--line); }
  .metrics { gap: 30px; }
  .metrics b { font-size: 22px; font-weight: 800; color: var(--ink); line-height: 1; }
  .metrics span { font-size: 11px; margin-top: 4px; display: block; }

  footer {
    position: absolute; left: 60px; right: 60px; bottom: 34px;
    font-size: 12px; color: var(--ink4); letter-spacing: .04em;
    display: flex; justify-content: space-between;
  }
  footer b { color: var(--accent); font-weight: 600; }
"""


def page_portrait(theme):
    return """<!DOCTYPE html>
<html lang="zh-CN"><head><meta charset="utf-8">
<style>
%(vars)s
%(base)s
%(layout)s
</style></head>
<body>
<div class="stage">
  <div class="grid-bg"></div>
  <div class="glow glow-a"></div>
  <div class="glow glow-b"></div>
  <div class="topline"></div>

  <header>
    <div class="brand">
      <div class="logo">云膳</div>
      <div>
        <div class="school">中国矿业大学徐海学院 · 计算机系</div>
        <div class="school-en">CHINA UNIVERSITY OF MINING AND TECHNOLOGY · XUHAI COLLEGE</div>
      </div>
    </div>
    <div class="ribbon">《软件工程课程设计》优秀项目展示</div>
  </header>

  <main>
    <div class="head-block">
      <div class="kicker">COURSE DESIGN · 2026</div>
      <h1>云膳外卖</h1>
      <div class="latin">YUNSHAN TAKEAWAY</div>
      <div class="lead">三端一体的在线外卖平台<i></i>全链路真实可跑</div>
      <p class="desc">
        顾客小程序点餐 → 商家端接单派送 → 后台端监管审计。后端单体 + 三个前端，
        模拟支付、WebSocket 实时来单、七态订单流转、优惠券与积分、库存沽清、
        骑手配送、财务对账，189 个接口全部打通。
      </p>
    </div>

    <div class="shots">
      <div class="shot shot--main">
        <img src="%(shot)s/shop-orders-w7.png" alt="">
        <span class="cap">商家端 · 订单处理</span>
      </div>
      <div class="shot shot--admin">
        <img src="%(shot)s/admin-overview-w7.png" alt="">
        <span class="cap">后台端 · 运营总览</span>
      </div>
      <div class="shot phone shot--phone">
        <img src="%(shot)s/miniprogram-menu-w7.png" alt="">
      </div>
    </div>

    <ul class="stack">
      <li><b>Spring Boot</b> 2.7.18</li>
      <li><b>JDK</b> 8</li>
      <li><b>MyBatis-Plus</b> 3.5.3</li>
      <li><b>MySQL</b> 8</li>
      <li><b>Redis</b> 5.0</li>
      <li><b>Vue</b> 2.6</li>
      <li><b>微信小程序</b></li>
      <li><b>WebSocket</b></li>
    </ul>

    <div class="bottom">
      <div class="author">
        <span class="label">项目作者</span>
        <span>计算机24-4班<em> · 王思瀚</em></span>
        <span class="sep">|</span>
        <span>学号 <em>2224052035</em></span>
      </div>
      <div class="metrics">
        <div><b>57,999</b><span>行主代码</span></div>
        <div><b>189</b><span>接口</span></div>
        <div><b>262</b><span>测试</span></div>
        <div><b>33</b><span>张表</span></div>
      </div>
    </div>
  </main>

  <footer>
    <span>2026 年 · <b>软件工程课程设计</b> · 中国矿业大学徐海学院计算机系</span>
    <span>github.com/wangshui051026/yunshan-takeaway</span>
  </footer>
</div>
</body></html>""" % {
        'vars': ':root {\n' + (DARK if theme == 'dark' else LIGHT) + '\n}',
        'base': BASE_CSS,
        'layout': PORTRAIT_CSS,
        'shot': SHOT,
    }


# ---------------------------------------------------------------------------

def render(name, html, w, h, scale=2):
    html_path = os.path.join(HERE, name + '.html')
    png = os.path.join(HERE, name + '.png')
    with open(html_path, 'w', encoding='utf-8', newline='\n') as f:
        f.write(html)
    cmd = [CHROME, '--headless=new', '--disable-gpu', '--hide-scrollbars',
           '--no-sandbox', '--force-device-scale-factor=%d' % scale,
           '--window-size=%d,%d' % (w, h),
           '--screenshot=' + png,
           'file:///' + html_path.replace('\\', '/')]
    r = subprocess.run(cmd, capture_output=True, text=True, timeout=120)
    ok = os.path.exists(png)
    size = os.path.getsize(png) if ok else 0
    print('%-28s %s  %dx%d  %s' % (name, 'OK ' if ok else 'FAIL', w, h,
                                    '%.0f KB' % (size / 1024)))
    if not ok:
        print(r.stderr[-400:])
    return ok


def main():
    os.makedirs(HERE, exist_ok=True)
    jobs = [
        ('promo-light-landscape', page_landscape('light'), 1600, 900),
        ('promo-dark-landscape', page_landscape('dark'), 1600, 900),
        ('promo-light-portrait', page_portrait('light'), 1200, 1600),
        ('promo-dark-portrait', page_portrait('dark'), 1200, 1600),
    ]
    ok = 0
    for name, html, w, h in jobs:
        ok += 1 if render(name, html, w, h) else 0
    print('\n%d / %d 张完成' % (ok, len(jobs)))
    return 0 if ok == len(jobs) else 1


if __name__ == '__main__':
    sys.exit(main())
