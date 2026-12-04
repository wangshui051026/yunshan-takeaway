# -*- coding: utf-8 -*-
"""
小程序页面 1:1 HTML 预览生成器（用于无微信开发者工具时的版式核对与截图）。

为什么需要它：转交文档记录的坑 #12 —— 微信开发者工具 CLI 报 `initialize`
（IDE 服务端口没开），自动化截图走不通。这里的做法是：
  把 WXML 的静态结构 + 真实数据 → 生成等价 HTML，
  WXSS 的 rpx 按 375px 视口折算成 px（1rpx = 375/750 px = 0.5px），
  再用无头 Chrome 截图。

**这不是模拟器实拍**，只能核对版式与配色，不能验证交互与真机渲染差异。
生成物在 docs/screenshots/miniprogram-*.png。

用法: python tools/mp_preview.py
"""
import io
import os
import re
import subprocess

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
MP = os.path.join(ROOT, 'yunshan-miniprogram')
OUT_DIR = os.path.join(ROOT, 'docs', 'screenshots')
TMP_DIR = os.path.join(ROOT, '.mp-preview')

CHROME = r"C:\Program Files\Google\Chrome\Application\chrome.exe"

# 375px 视口下 1rpx = 0.5px
RPX = 0.5


def read(path):
    with io.open(path, encoding='utf-8') as f:
        return f.read()


def wxss_to_css(wxss):
    """rpx → px，去掉小程序特有的 @import 与 page 选择器。"""
    css = wxss

    def conv(m):
        val = float(m.group(1)) * RPX
        return ('%gpx' % val) if val else '0'

    css = re.sub(r'(-?\d+(?:\.\d+)?)rpx', conv, css)
    # page { --xxx } 里的变量要提升到 :root
    css = css.replace('page {', ':root {')
    css = re.sub(r'@import[^;]+;', '', css)
    return css


def build_html(page, body_html, extra_css=''):
    app_wxss = wxss_to_css(read(os.path.join(MP, 'app.wxss')))
    page_wxss = wxss_to_css(read(os.path.join(MP, 'pages', page, page + '.wxss')))
    return """<!DOCTYPE html>
<html lang="zh-CN"><head><meta charset="utf-8">
<meta name="viewport" content="width=375, initial-scale=1">
<style>
* { box-sizing: border-box; margin: 0; padding: 0; }
body { margin: 0; background: #faf7f2; font-family: -apple-system, "PingFang SC", "Microsoft YaHei", sans-serif;
       -webkit-font-smoothing: antialiased; }
/* 小程序里 view/text 是块级/行内语义，这里对齐 */
view, text, scroll-view, image, block { display: block; }
text { display: inline; }
image { display: block; object-fit: cover; }
button { border: 0; background: none; font: inherit; }
""" + app_wxss + "\n" + page_wxss + "\n" + extra_css + """
</style></head><body>""" + body_html + "</body></html>"


def shot(html_path, png_path, height=900):
    args = [CHROME, '--headless=new', '--disable-gpu', '--no-sandbox',
            '--hide-scrollbars', '--force-device-scale-factor=2',
            '--window-size=375,%d' % height,
            '--virtual-time-budget=4000',
            '--screenshot=' + png_path,
            'file:///' + html_path.replace('\\', '/')]
    subprocess.run(args, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=90)


def main():
    os.makedirs(TMP_DIR, exist_ok=True)
    os.makedirs(OUT_DIR, exist_ok=True)
    jobs = []

    # ---------------- 菜单页（含套餐分类） ----------------
    menu_body = """
<view class="page">
  <view class="hero">
    <view class="hero-row">
      <view class="logo serif">云膳</view>
      <view class="hero-text">
        <view class="shop-name">云膳小馆</view>
        <view class="shop-meta">距你 1.2 km · 约 30 分钟</view>
      </view>
      <view class="hero-badge">营业中</view>
    </view>
    <view class="notice">本店为课程设计演示店，支付与短信均为本地模拟</view>
  </view>

  <scroll-view class="cats">
    <view class="cat is-active"><text>本店热销</text><text class="cat-count">4</text></view>
    <view class="cat"><text>招牌荤菜</text><text class="cat-count">3</text></view>
    <view class="cat"><text>清爽素菜</text><text class="cat-count">3</text></view>
    <view class="cat is-setmeal"><text>超值套餐</text><text class="cat-count">2</text></view>
  </scroll-view>

  <view class="list">
    <view class="dish">
      <image class="dish-img" src="http://127.0.0.1:8080/images/dish/gongbao.jpg"></image>
      <view class="dish-main">
        <view class="dish-name">宫保鸡丁</view>
        <view class="dish-desc">花生米脆，微辣回甜</view>
        <view class="rate"><text class="stars">★★★★★</text><text class="rate-score">4.7</text><text class="rate-count">3 条评价</text></view>
        <view class="dish-foot">
          <view class="price-line"><text class="price amount">¥28.00</text></view>
          <view class="spec-btn">选规格</view>
        </view>
      </view>
    </view>

    <view class="dish is-setmeal">
      <view class="dish-img-wrap">
        <image class="dish-img" src="http://127.0.0.1:8080/images/setmeal/work.jpg"></image>
        <view class="meal-tag">套餐 · 含 3 件</view>
      </view>
      <view class="dish-main">
        <view class="dish-name">单人工作餐</view>
        <view class="dish-desc">宫保鸡丁 + 米饭 + 紫菜蛋花汤</view>
        <view class="rate"><text class="meal-save">比单点省 ¥6.00</text></view>
        <view class="dish-foot">
          <view class="price-line"><text class="price amount">¥32.00</text><text class="price-was">¥38.00</text></view>
          <view class="add">＋</view>
        </view>
      </view>
    </view>

    <view class="dish is-setmeal">
      <view class="dish-img-wrap">
        <image class="dish-img" src="http://127.0.0.1:8080/images/setmeal/double.jpg"></image>
        <view class="meal-tag">套餐 · 含 4 件</view>
      </view>
      <view class="dish-main">
        <view class="dish-name">双人套餐</view>
        <view class="dish-desc">红烧肉 + 清炒时蔬 + 2 份米饭 + 酸梅汤</view>
        <view class="rate"><text class="meal-save">比单点省 ¥8.00</text></view>
        <view class="dish-foot">
          <view class="price-line"><text class="price amount">¥56.00</text><text class="price-was">¥64.00</text></view>
          <view class="add">＋</view>
        </view>
      </view>
    </view>
  </view>

  <view class="cart-space"></view>
  <view class="cartbar is-on">
    <view class="cartbar-left">
      <view class="bag"><view class="bag-count">2</view></view>
      <view class="cartbar-sum">
        <text class="sum amount">¥60.00</text>
        <text class="sum-label">已选 2 件</text>
      </view>
    </view>
    <view class="cartbar-btn">去结算</view>
  </view>
</view>
"""
    jobs.append(('menu', menu_body, 1000, 'miniprogram-menu-w7.png'))

    # ---------------- 套餐详情页 ----------------
    setmeal_body = """
<view class="page">
  <view class="hero">
    <image class="hero-img" src="http://127.0.0.1:8080/images/setmeal/double.jpg"></image>
    <view class="hero-shade"></view>
    <view class="hero-badge"><text class="hero-badge-tag">套餐</text><text class="hero-badge-sep">·</text><text class="hero-badge-count">含 4 件</text></view>
  </view>

  <view class="sheet">
    <view class="card title-card">
      <view class="title-row">
        <view class="title-main">
          <view class="title-name">双人套餐</view>
          <view class="title-desc">红烧肉 + 清炒时蔬 + 2 份米饭 + 酸梅汤</view>
        </view>
        <view class="title-price">
          <text class="price amount">¥56.00</text>
          <text class="price-was">¥64.00</text>
        </view>
      </view>
      <view class="save-strip"><text class="save-mark">省</text><text class="save-text">比单点便宜 ¥8.00</text></view>
    </view>

    <view class="card list-card">
      <view class="card-head"><text class="card-title">这套里有什么</text><text class="card-note">共 5 份</text></view>

      <view class="item">
        <image class="item-img" src="http://127.0.0.1:8080/images/dish/hongshao.jpg"></image>
        <view class="item-main"><view class="item-name">红烧肉</view><view class="item-price">¥42.00</view></view>
        <view class="item-copies">×1</view>
      </view>
      <view class="item">
        <image class="item-img" src="http://127.0.0.1:8080/images/dish/shishu.jpg"></image>
        <view class="item-main"><view class="item-name">清炒时蔬</view><view class="item-price">¥12.00</view></view>
        <view class="item-copies">×1</view>
      </view>
      <view class="item">
        <image class="item-img" src="http://127.0.0.1:8080/images/dish/mifan.jpg"></image>
        <view class="item-main"><view class="item-name">米饭</view><view class="item-price">¥2.00</view></view>
        <view class="item-copies">×2</view>
      </view>
      <view class="item">
        <image class="item-img" src="http://127.0.0.1:8080/images/dish/suanmei.jpg"></image>
        <view class="item-main"><view class="item-name">酸梅汤</view><view class="item-price">¥6.00</view></view>
        <view class="item-copies">×1</view>
      </view>

      <view class="sum-row"><text class="sum-label">单点合计</text><text class="sum-value">¥64.00</text></view>
      <view class="sum-row is-final"><text class="sum-label">套餐价</text><text class="sum-value is-ember">¥56.00</text></view>
    </view>

    <view class="tip">套餐里的菜不单独选规格，口味需求写在订单备注里即可。</view>
  </view>

  <view class="bar-space"></view>
  <view class="bar">
    <view class="stepper"><view class="step is-off">−</view><text class="step-num">1</text><view class="step">＋</view></view>
    <view class="bar-total"><text class="bar-label">合计</text><text class="bar-amount amount">¥56.00</text></view>
    <view class="bar-btn">加入购物车</view>
  </view>
</view>
"""
    jobs.append(('setmeal', setmeal_body, 1000, 'miniprogram-setmeal-w7.png'))

    # ---------------- 评价页 ----------------
    review_body = """
<view class="page">
  <view class="head">
    <view class="head-title">这一单吃着怎么样</view>
    <view class="head-sub">给每道菜打个分，写两句也行 —— 商家和后面点单的人都会看到</view>
  </view>

  <view class="card">
    <view class="item">
      <view class="item-head">
        <image class="item-img" src="http://127.0.0.1:8080/images/dish/gongbao.jpg"></image>
        <view class="item-info"><view class="item-name">宫保鸡丁</view><view class="item-flavor">中辣</view></view>
      </view>
      <view class="stars">
        <view class="star is-on">★</view><view class="star is-on">★</view>
        <view class="star is-on">★</view><view class="star is-on">★</view>
        <view class="star is-on">★</view>
        <text class="star-label">超赞</text>
      </view>
      <textarea class="content-input">花生米很脆，辣度刚好，下饭神器</textarea>
    </view>

    <view class="item">
      <view class="item-head">
        <image class="item-img" src="http://127.0.0.1:8080/images/dish/mifan.jpg"></image>
        <view class="item-info"><view class="item-name">米饭</view></view>
      </view>
      <view class="stars">
        <view class="star is-on">★</view><view class="star is-on">★</view>
        <view class="star is-on">★</view><view class="star is-on">★</view>
        <view class="star">★</view>
        <text class="star-label">满意</text>
      </view>
      <textarea class="content-input">软硬合适</textarea>
    </view>
  </view>

  <view class="tip">评价提交后不能修改，也不会影响这一单的金额与状态。</view>
  <view class="bar-space"></view>
  <view class="bar"><view class="bar-btn">提交评价</view></view>
</view>
"""
    jobs.append(('review', review_body, 900, 'miniprogram-review-w7.png'))

    for page, body, height, out in jobs:
        html = build_html(page, body)
        hp = os.path.join(TMP_DIR, page + '.html')
        with io.open(hp, 'w', encoding='utf-8') as f:
            f.write(html)
        png = os.path.join(OUT_DIR, out)
        shot(hp, png, height)
        print('  %-22s → %s' % (out, 'OK' if os.path.exists(png) else 'FAIL'))


if __name__ == '__main__':
    main()
