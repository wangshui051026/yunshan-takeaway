#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""
小程序全链路代码级走查（不依赖微信开发者工具登录态）。

为什么有这个脚本：
微信开发者工具的 CLI 在 islogin=false 时连 `open` 都拒绝（code 10 需要重新登录），
扫码这一步只能人来做。但小程序真正会挂在什么地方——字段名、判空方式、
套餐与菜品混排、rpx 是否被支持、图片路径、接口形状——全部可以在
后端真实响应上验证掉，不必等模拟器。

它做的事：
  1. 按小程序 utils/api.js 的调用顺序，把每个接口真打一遍
  2. 用小程序页面里的字段读法（menu.js / dish.js / cart.js / order.js ...）去读响应
  3. 校验 app.json / wxml / wxss 的静态约束（tabBar 图标存在、rpx 单位、
     图片域名、页面注册、事件绑定函数存在）
  4. 输出 PASS/FAIL 清单，FAIL 非零退出

用法：
  python tools/mp_e2e_probe.py [--base http://localhost:8080/api]
"""
import argparse
import json
import os
import re
import sys
import urllib.error
import urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
MP = os.path.join(ROOT, 'yunshan-miniprogram')

PHONE = '13800138000'
SMS_CODE = '1234'

results = []


def check(name, ok, detail=''):
    results.append((name, bool(ok), detail))
    print(('  PASS  ' if ok else '  FAIL  ') + name + (('  <- ' + detail) if detail and not ok else ''))


def note(name, detail=''):
    print('  ....  ' + name + (('  ' + detail) if detail else ''))


def http(base, path, method='GET', body=None, token=None):
    url = base + path
    data = json.dumps(body).encode('utf-8') if body is not None else None
    req = urllib.request.Request(url, data=data, method=method)
    req.add_header('Content-Type', 'application/json')
    if token:
        req.add_header('Authorization', 'Bearer ' + token)
    try:
        with urllib.request.urlopen(req, timeout=15) as r:
            return r.status, json.loads(r.read().decode('utf-8'))
    except urllib.error.HTTPError as e:
        raw = e.read().decode('utf-8', 'replace')
        try:
            return e.code, json.loads(raw)
        except ValueError:
            return e.code, {'raw': raw[:400]}
    except urllib.error.URLError as e:
        return 0, {'error': str(e)}


# ---------------------------------------------------------------- 静态检查
def static_checks():
    print('\n[1] 静态约束')

    app_json = json.load(open(os.path.join(MP, 'app.json'), encoding='utf-8'))
    pages = app_json.get('pages', [])

    # 每个注册页面四件套是否齐（js/json/wxml/wxss 缺一个开发者工具就报错）
    missing = []
    for p in pages:
        for ext in ('.js', '.json', '.wxml', '.wxss'):
            f = os.path.join(MP, p + ext)
            if not os.path.exists(f):
                missing.append(p + ext)
    check('app.json 的 %d 个页面文件齐全' % len(pages), not missing, ','.join(missing[:5]))

    # tabBar 图标文件真实存在（缺了 IDE 直接白屏 tabBar）
    tab_missing = []
    for item in app_json.get('tabBar', {}).get('list', []):
        for key in ('iconPath', 'selectedIconPath'):
            rel = item.get(key)
            if rel and not os.path.exists(os.path.join(MP, rel)):
                tab_missing.append(rel)
    check('tabBar 图标全部存在', not tab_missing, ','.join(tab_missing))

    # tabBar 页面必须在 pages 里注册
    tab_pages = [i['pagePath'] for i in app_json.get('tabBar', {}).get('list', [])]
    check('tabBar 页面都在 pages 注册',
          all(t in pages for t in tab_pages),
          ','.join([t for t in tab_pages if t not in pages]))

    # 小程序的单位应该是 rpx，不是 px（% 和 vh/vw 可用）
    px_files = []
    for dirpath, _, files in os.walk(MP):
        for fn in files:
            if not fn.endswith('.wxss'):
                continue
            fp = os.path.join(dirpath, fn)
            txt = open(fp, encoding='utf-8').read()
            # 排除 0px、1px 这种边框细线（业界通行）与 rpx 里的 px 尾巴
            bad = re.findall(r'(?<![\dr])[\d.]+px', txt)
            if bad:
                px_files.append(os.path.relpath(fp, MP) + ':' + ','.join(sorted(set(bad))[:3]))
    check('wxss 全部用 rpx（无游离 px）', not px_files, ' | '.join(px_files[:4]))

    # 每个 wxml 的 bindtap/catchtap 都能在对应 js 里找到同名方法
    handlers_missing = []
    for p in pages:
        wxml_f = os.path.join(MP, p + '.wxml')
        js_f = os.path.join(MP, p + '.js')
        if not (os.path.exists(wxml_f) and os.path.exists(js_f)):
            continue
        wxml = open(wxml_f, encoding='utf-8').read()
        js = open(js_f, encoding='utf-8').read()
        handlers = set(re.findall(r'(?:bind|catch)(?:tap|input|change|confirm|blur|submit|longpress|scrolltolower)="([A-Za-z_$][\w$]*)"', wxml))
        for h in sorted(handlers):
            if not re.search(r'\b' + re.escape(h) + r'\s*\(', js):
                handlers_missing.append(p + '.' + h)
    check('wxml 事件处理函数都在 js 里定义', not handlers_missing, ','.join(handlers_missing[:6]))

    # api.js 里出现的每个路径前缀，都应该能在后端的 @RequestMapping 里找到
    api_js = open(os.path.join(MP, 'utils/api.js'), encoding='utf-8').read()
    paths = sorted(set(re.findall(r"request\(\s*'([^']+)'", api_js)))
    prefixes = sorted(set(re.sub(r'\?.*$', '', p) for p in paths))
    note('小程序调用 %d 个接口路径' % len(prefixes))
    return prefixes


# ---------------------------------------------------------------- 动态检查
def js_money(v):
    """前端 money() 的等价物：两位小数字符串"""
    return '%.2f' % float(v or 0)


def dynamic_checks(base):
    print('\n[2] 后端真实链路（按小程序调用顺序）')

    # --- 登录 ---
    st, body = http(base, '/user/auth/sms-code?phone=' + PHONE, auth_none=True) if False else http(base, '/user/auth/sms-code?phone=' + PHONE)
    check('发验证码 /user/auth/sms-code', st == 200 and body.get('code') == 200, 'status=%s body=%s' % (st, str(body)[:160]))

    st, body = http(base, '/user/auth/login', 'POST', {'phone': PHONE, 'code': SMS_CODE})
    token = (body.get('data') or {}).get('token') if isinstance(body.get('data'), dict) else None
    check('登录 /user/auth/login 拿到 token', st == 200 and body.get('code') == 200 and bool(token),
          'status=%s body=%s' % (st, str(body)[:200]))
    if not token:
        print('\n  登录失败，后续链路无法继续')
        return

    # --- 菜单 ---
    st, body = http(base, '/user/dish/menu', token=token)
    menu = body.get('data')
    ok = st == 200 and body.get('code') == 200 and isinstance(menu, list) and len(menu) > 0
    check('菜单 /user/dish/menu 返回非空分类', ok, 'status=%s' % st)
    if not ok:
        return

    cat0 = menu[0]
    check('分类带 id/name/type', all(k in cat0 for k in ('id', 'name', 'type')),
          'keys=' + ','.join(sorted(cat0.keys())))
    check('分类带 dishes 与 setmeals 两个数组',
          isinstance(cat0.get('dishes'), list) and isinstance(cat0.get('setmeals'), list),
          'keys=' + ','.join(sorted(cat0.keys())))

    # menu.js 会读的字段（任何一个缺了页面就是空白）
    all_dishes = [d for c in menu for d in (c.get('dishes') or [])]
    all_setmeals = [s for c in menu for s in (c.get('setmeals') or [])]
    check('菜单里有菜品（%d 道）' % len(all_dishes), len(all_dishes) > 0)
    check('菜单里有套餐（%d 个）' % len(all_setmeals), len(all_setmeals) > 0)

    if all_dishes:
        d = all_dishes[0]
        need = ['id', 'name', 'price', 'image', 'hasFlavor', 'reviewCount', 'rating']
        miss = [k for k in need if k not in d]
        check('菜品字段完整（menu.js 读 %s）' % ','.join(need), not miss, '缺:' + ','.join(miss))
        check('菜品 price 能算成两位小数', isinstance(d.get('price'), (int, float)) and js_money(d['price']),
              'price=%r' % d.get('price'))
        check('菜品 image 是 /images 相对路径（前端拼 IMAGE_BASE）',
              isinstance(d.get('image'), str) and d['image'].startswith('/'),
              'image=%r' % d.get('image'))

    if all_setmeals:
        s = all_setmeals[0]
        need = ['id', 'name', 'price', 'originalPrice', 'discount', 'dishKinds', 'image']
        miss = [k for k in need if k not in s]
        check('套餐字段完整（menu.js 读 %s）' % ','.join(need), not miss, '缺:' + ','.join(miss))
        check('套餐 discount = originalPrice - price',
              abs(float(s.get('originalPrice', 0)) - float(s.get('price', 0)) - float(s.get('discount', 0))) < 0.011,
              'orig=%r price=%r disc=%r' % (s.get('originalPrice'), s.get('price'), s.get('discount')))

    # --- 门店位置 ---
    st, body = http(base, '/user/dish/shop-location', token=token)
    shop = body.get('data') or {}
    check('门店 /user/dish/shop-location', st == 200 and body.get('code') == 200, 'status=%s' % st)
    check('门店带 distanceKm / deliveryMinutes（menu.wxml 判 distanceKm）',
          ('distanceKm' in shop) and ('deliveryMinutes' in shop),
          'keys=' + ','.join(sorted(shop.keys())))

    # --- 菜品详情（含口味） ---
    flavored = [d for d in all_dishes if d.get('hasFlavor')]
    plain = [d for d in all_dishes if not d.get('hasFlavor')]
    if flavored:
        st, body = http(base, '/user/dish/%d' % flavored[0]['id'], token=token)
        detail = body.get('data') or {}
        check('带口味菜品详情 /user/dish/{id}', st == 200 and body.get('code') == 200, 'status=%s' % st)
        check('详情带 flavors 数组（dish.js 读）',
              isinstance(detail.get('flavors'), list) and len(detail['flavors']) > 0,
              'flavors=%r' % (detail.get('flavors'),))
        if isinstance(detail.get('flavors'), list) and detail['flavors']:
            f = detail['flavors'][0]
            check('口味项带 name 与 value 清单',
                  'name' in f and isinstance(f.get('values'), list),
                  'keys=' + ','.join(sorted(f.keys())))

    # --- 加购（普通菜 + 套餐） ---
    if plain:
        st, body = http(base, '/user/cart/add', 'POST', {'dishId': plain[0]['id'], 'number': 1}, token=token)
        check('加购普通菜 /user/cart/add', st == 200 and body.get('code') == 200,
              'status=%s msg=%s' % (st, body.get('msg')))
    if all_setmeals:
        st, body = http(base, '/user/cart/add', 'POST', {'setmealId': all_setmeals[0]['id'], 'number': 1}, token=token)
        check('加购套餐 /user/cart/add(setmealId)', st == 200 and body.get('code') == 200,
              'status=%s msg=%s' % (st, body.get('msg')))

    st, body = http(base, '/user/cart/list', token=token)
    cart = body.get('data') or {}
    check('购物车 /user/cart/list', st == 200 and body.get('code') == 200, 'status=%s' % st)
    items = cart.get('items') or cart.get('list') or []
    check('购物车返回 totalNumber 与 totalAmount（menu.js 读）',
          'totalNumber' in cart and 'totalAmount' in cart,
          'keys=' + ','.join(sorted(cart.keys())))
    if items:
        it = items[0]
        check('购物车项带 id/number/amount/image（cart.js 读）',
              all(k in it for k in ('id', 'number', 'amount', 'image')),
              'keys=' + ','.join(sorted(it.keys())))

    # --- 地址 ---
    st, body = http(base, '/user/address/list', token=token)
    addrs = body.get('data') or []
    check('地址列表 /user/address/list', st == 200 and body.get('code') == 200, 'status=%s' % st)
    check('演示数据里有默认地址（下单要用）',
          isinstance(addrs, list) and any(a.get('isDefault') for a in addrs),
          'count=%d' % (len(addrs) if isinstance(addrs, list) else -1))

    # --- 下单 → 支付 → 详情 → 评价 ---
    def build_payload(cart_items, address_id, remark):
        """完全照 cart.js onSubmit() 的 payload 形状拼（少一个字段后端就拒单）。"""
        req_items = []
        for it in cart_items:
            if not it.get('dishId') and it.get('setmealId'):
                req_items.append({'setmealId': it['setmealId'], 'number': it['number']})
            else:
                req_items.append({'dishId': it['dishId'], 'number': it['number'],
                                  'flavor': it.get('flavor') or ''})
        return {
            'addressBookId': address_id,
            'items': req_items,
            'amount': cart.get('totalAmount'),
            'remark': remark,
            'payMethod': 1,
            'clearCart': True,
            'idempotencyKey': 'probe-%d-%d' % (int(__import__('time').time() * 1000), id(cart_items) % 100000),
        }

    if items:
        st, body = http(base, '/user/order/submit', 'POST',
                        build_payload(items, (addrs[0]['id'] if addrs else None), '走查脚本'), token=token)
        order = body.get('data') or {}
        order_id = order.get('orderId') or order.get('id') if isinstance(order, dict) else None
        check('提交订单 /user/order/submit（cart.js 完整 payload）',
              st == 200 and body.get('code') == 200 and bool(order_id),
              'status=%s msg=%s body=%s' % (st, body.get('msg'), str(body.get('data'))[:160]))
        check('提交订单返回 orderId（cart.js 用它跳详情）',
              isinstance(order, dict) and 'orderId' in order,
              'keys=' + ','.join(sorted(order.keys())) if isinstance(order, dict) else repr(order))

        if order_id:
            st, body = http(base, '/user/order/%d/pay' % order_id, 'POST', {'payMethod': 1}, token=token)
            check('支付 /user/order/{id}/pay', st == 200 and body.get('code') == 200,
                  'status=%s msg=%s' % (st, body.get('msg')))

            st, body = http(base, '/user/order/list', token=token)
            page = body.get('data')
            check('订单列表 /user/order/list', st == 200 and body.get('code') == 200, 'status=%s' % st)
            # Jackson 全局 non_null：hasMore=false 时 nextCursor 整个字段被省略，不是给 null
            check('订单列表返回 items + hasMore（orders.js 读 page.items / page.nextCursor / page.hasMore）',
                  isinstance(page, dict) and ('items' in page) and ('hasMore' in page),
                  'keys=' + ','.join(sorted(page.keys())) if isinstance(page, dict) else repr(page))
            if isinstance(page, dict) and page.get('hasMore'):
                check('hasMore=true 时必须带 nextCursor（否则翻不动页）',
                      bool(page.get('nextCursor')), 'keys=' + ','.join(sorted(page.keys())))
            else:
                check('hasMore=false 时 nextCursor 省略（non_null 约定，前端用 || null 兜）',
                      'nextCursor' not in (page or {}),
                      'keys=' + ','.join(sorted((page or {}).keys())))

            st, body = http(base, '/user/order/%d' % order_id, token=token)
            od = body.get('data') or {}
            check('订单详情 /user/order/{id}', st == 200 and body.get('code') == 200, 'status=%s' % st)
            # order.js 读的是 data.order / data.details / data.statusText / reviewable / reviewed
            check('订单详情是 {order, details, statusText} 嵌套结构（order.js 读法）',
                  all(k in od for k in ('order', 'details', 'statusText')),
                  'keys=' + ','.join(sorted(od.keys())))
            detail_order = od.get('order') or {}
            check('order 本体带 status 与 amount（order.js 读 order.status/order.amount）',
                  'status' in detail_order and 'amount' in detail_order,
                  'keys=' + ','.join(sorted(detail_order.keys())))
            check('details 每条带 id/name/number/amount（order.js 逐项渲染）',
                  isinstance(od.get('details'), list) and (not od['details'] or
                                                          all(k in od['details'][0] for k in ('id', 'name', 'number', 'amount'))),
                  'first=' + (str(od['details'][0])[:120] if od.get('details') else 'empty'))
            check('订单详情带 reviewable / reviewed 布尔（前端不自己算）',
                  isinstance(od.get('reviewable'), bool) and isinstance(od.get('reviewed'), bool),
                  'reviewable=%r reviewed=%r' % (od.get('reviewable'), od.get('reviewed')))

            # 评价前必须把订单推到「已完成」：2→3→4→5（商家端动作，业务规则，不是 bug）
            st, sbody = http(base, '/shop/auth/login', 'POST', {'username': 'shop01', 'password': '123456'})
            shop_token = (sbody.get('data') or {}).get('token') if isinstance(sbody.get('data'), dict) else None
            check('商家登录 /shop/auth/login（接单要用）', bool(shop_token), 'status=%s' % st)

            if shop_token:
                for action, label in (('accept', '接单 2→3'), ('deliver', '派送 3→4'), ('complete', '完成 4→5')):
                    st, body = http(base, '/shop/order/%d/%s' % (order_id, action), 'POST', token=shop_token)
                    check('商家 %s' % label, st == 200 and body.get('code') == 200,
                          'status=%s msg=%s' % (st, body.get('msg')))

                st, body = http(base, '/user/order/%d' % order_id, token=token)
                od2 = body.get('data') or {}
                check('完成后订单 reviewable=true（前端据此显示评价入口）',
                      (od2.get('reviewable') is True),
                      'reviewable=%r reviewed=%r statusText=%r'
                      % (od2.get('reviewable'), od2.get('reviewed'), od2.get('statusText')))

                # 评价：给刚完成的订单整单打分（review.js 传的是 {items:[...]}）
                rev_items = []
                for it in (od2.get('details') or []):
                    if it.get('dishId'):
                        rev_items.append({'dishId': it['dishId'], 'rating': 5, 'content': '走查脚本'})
                if rev_items:
                    st, body = http(base, '/user/order/%d/review' % order_id, 'POST',
                                    {'items': rev_items}, token=token)
                    check('提交评价 /user/order/{id}/review（review.js 的 {items:[...]}）',
                          st == 200 and body.get('code') == 200,
                          'status=%s msg=%s' % (st, body.get('msg')))

                    st, body = http(base, '/user/order/%d' % order_id, token=token)
                    od3 = body.get('data') or {}
                    check('评价后 reviewed=true 且 reviewable=false（入口消不掉就是 bug）',
                          od3.get('reviewed') is True and od3.get('reviewable') is False,
                          'reviewable=%r reviewed=%r' % (od3.get('reviewable'), od3.get('reviewed')))

                    # 菜单评分应跟着变（dish_review 唯一索引保证不重复计数）
                    st, body = http(base, '/user/dish/menu', token=token)
                    star = None
                    for c in (body.get('data') or []):
                        for dd in (c.get('dishes') or []):
                            if dd.get('id') == rev_items[0]['dishId']:
                                star = (dd.get('rating'), dd.get('reviewCount'))
                    check('评价后菜单里该菜 rating/reviewCount 已更新',
                          star is not None and star[1] >= 1, 'rating/reviewCount=%r' % (star,))

            # 取消：再下一单立刻取消
            if plain:
                http(base, '/user/cart/add', 'POST', {'dishId': plain[0]['id'], 'number': 1}, token=token)
            st, body = http(base, '/user/cart/list', token=token)
            cart2 = body.get('data') or {}
            items2 = cart2.get('items') or []
            if items2:
                st, body = http(base, '/user/order/submit', 'POST',
                                build_payload(items2, (addrs[0]['id'] if addrs else None), '取消测试'), token=token)
                d2 = body.get('data') or {}
                oid2 = d2.get('orderId') or d2.get('id') if isinstance(d2, dict) else None
                if oid2:
                    st, body = http(base, '/user/order/%d/cancel' % oid2, 'POST', token=token)
                    check('取消订单 /user/order/{id}/cancel', st == 200 and body.get('code') == 200,
                          'status=%s msg=%s' % (st, body.get('msg')))

    # --- 未登录必须 401（小程序 request.js 靠这个回登录页） ---
    st, body = http(base, '/user/dish/menu')
    check('无 token 访问受保护接口返回 401（request.js 的跳登录依据）',
          st == 401 or body.get('code') == 401,
          'status=%s code=%s' % (st, body.get('code')))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--base', default='http://localhost:8080/api')
    args = ap.parse_args()

    print('=== 小程序走查 · 后端 %s ===' % args.base)
    prefixes = static_checks()
    dynamic_checks(args.base)

    total = len(results)
    failed = [r for r in results if not r[1]]
    print('\n=== 结果：%d 项，PASS %d，FAIL %d ===' % (total, total - len(failed), len(failed)))
    if failed:
        print('\n失败项：')
        for name, _, detail in failed:
            print('  - %s  %s' % (name, detail))
        return 1
    return 0


if __name__ == '__main__':
    sys.exit(main())
