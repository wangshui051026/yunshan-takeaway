/**
 * 模拟器里走完整下单闭环：加购 → 购物车 → 提交 → 支付 → 商家接单派送完成 → 评价。
 *
 * mp_live_walk.js 只验「每一页能不能打开」；这个脚本验「真点下去会怎样」——
 * 这是 HTML 代理渲染永远测不到的部分。
 *
 * 用法：node tools/mp_order_flow.js [--port 9421]
 */
const automator = require('../.mp-auto/node_modules/miniprogram-automator')
const fs = require('fs')
const path = require('path')

const ROOT = path.resolve(__dirname, '..')
const OUT = path.join(ROOT, 'docs', 'screenshots')
const API = 'http://localhost:8080/api'

const args = process.argv.slice(2)
const portArg = args.indexOf('--port')
const PORT = portArg >= 0 ? Number(args[portArg + 1]) : 9421
const sleep = ms => new Promise(r => setTimeout(r, ms))

const report = []
function rec(name, ok, detail) {
  report.push({ name, ok, detail })
  console.log((ok ? '  PASS  ' : '  FAIL  ') + name + (detail && !ok ? '  <- ' + detail : ''))
}
function note(m) { console.log('  ....  ' + m) }

async function shot(mp, name) {
  const file = path.join(OUT, 'mp-flow-' + name + '.png')
  try {
    await mp.screenshot({ path: file })
    note('截图 ' + path.basename(file))
  } catch (e) {
    note('截图失败 ' + name + ' ' + String(e.message || e).slice(0, 80))
  }
}

// 商家端动作走 HTTP（小程序里没有商家入口，但订单状态必须推进才能评价）
async function api(p, method = 'GET', body, token) {
  const res = await fetch(API + p, {
    method,
    headers: Object.assign({ 'Content-Type': 'application/json' },
      token ? { Authorization: 'Bearer ' + token } : {}),
    body: body ? JSON.stringify(body) : undefined
  })
  return res.json().catch(() => ({}))
}

async function main() {
  console.log('=== 下单闭环 · ws://127.0.0.1:' + PORT + ' ===')
  let mp
  try {
    mp = await automator.connect({ wsEndpoint: 'ws://127.0.0.1:' + PORT })
  } catch (e) {
    console.error('连接失败：' + (e.message || e))
    process.exit(2)
  }

  // 确认已登录（这个脚本不重复走登录，登录由 mp_live_walk.js 完成）
  const tok = await mp.evaluate(() => wx.getStorageSync('yunshan_user_token'))
  rec('模拟器里已有登录 token', !!tok, tok ? '' : '先跑 mp_live_walk.js 登录')
  if (!tok) { await mp.disconnect(); process.exit(1) }

  // ---------- 1. 回菜单，加一道菜 ----------
  await mp.switchTab('/pages/menu/menu')
  await sleep(2000)
  let page = await mp.currentPage()
  rec('回到菜单页', page.path === 'pages/menu/menu', page.path)

  // 先清空上一轮可能留的购物车，避免金额累加
  try {
    const cart = await api('/user/cart/list', 'GET', null, tok)
    const oldItems = ((cart.data || {}).items || [])
    for (const it of oldItems) {
      await api('/user/cart/' + it.id, 'DELETE', null, tok)
    }
    // 清完要让页面重新拉一次（refreshCart 只在 menu 页有，load 是通用入口）
    if (oldItems.length) {
      await page.callMethod('loadAll').catch(() => {})
      await sleep(1200)
    }
    note('已清空购物车 ' + oldItems.length + ' 项')
  } catch (e) {
    note('清购物车跳过：' + String(e.message || e).slice(0, 60))
  }

  // 点第一道菜的「＋」（无规格的菜才直接加购；有规格的按钮是「选规格」）
  let added = false
  try {
    const addBtns = await page.$$('.add')
    if (addBtns.length) {
      await addBtns[0].tap()
      await sleep(1500)
      added = true
      note('点了第一个「＋」')
    }
  } catch (e) { note('加购异常 ' + String(e.message || e).slice(0, 60)) }

  const d1 = await page.data()
  rec('加购后购物车数字 > 0', (d1.cart || {}).totalNumber > 0, JSON.stringify(d1.cart || {}))
  await shot(mp, '01-added')

  // ---------- 2. 进购物车提交 ----------
  await mp.switchTab('/pages/cart/cart')
  await sleep(2000)
  page = await mp.currentPage()
  const cd = await page.data()
  rec('购物车有 items', Array.isArray(cd.items) && cd.items.length > 0, 'len=' + (cd.items || []).length)
  rec('购物车有收货地址', !!(cd.address && cd.address.id), JSON.stringify(cd.address || {}).slice(0, 80))
  await shot(mp, '02-cart')

  const before = await api('/user/order/list?size=5', 'GET', null, tok)
  const beforeIds = new Set(((before.data || {}).items || []).map(o => o.id))

  // 点「提交订单」（cart.wxml 里是 .footer-btn）
  let submitted = false
  try {
    const btns = await page.$$('.footer-btn')
    for (const b of btns) {
      const t = (await b.text()) || ''
      if (/提交/.test(t)) {
        await b.tap()
        submitted = true
        note('点了「' + t.trim() + '」')
        break
      }
    }
  } catch (e) { note('提交异常 ' + String(e.message || e).slice(0, 60)) }
  rec('点了提交订单', submitted)
  await sleep(3500)

  page = await mp.currentPage()
  note('提交后页面 ' + page.path)
  rec('提交后自动跳到订单详情 pages/order/order', page.path === 'pages/order/order', page.path)
  await shot(mp, '03-submitted')

  // 拿新订单 id
  const after = await api('/user/order/list?size=5', 'GET', null, tok)
  const newOrders = ((after.data || {}).items || []).filter(o => !beforeIds.has(o.id))
  const orderId = newOrders.length ? newOrders[0].id : null
  rec('后端真的产生了新订单', !!orderId, orderId ? 'id=' + orderId : '列表里没找到新单')

  if (!orderId) {
    await mp.disconnect()
    process.exit(1)
  }

  const od = await page.data()
  rec('详情页 order.id 与新单一致',
    String((od.order || {}).id) === String(orderId),
    'page=' + (od.order || {}).id + ' api=' + orderId)
  rec('新单初始状态是待付款（canPay=true）', od.canPay === true, 'canPay=' + od.canPay)
  rec('详情页有明细与流程记录',
    Array.isArray(od.details) && od.details.length > 0 && Array.isArray(od.steps) && od.steps.length >= 4,
    'details=' + (od.details || []).length + ' steps=' + (od.steps || []).length)

  // ---------- 3. 点「立即支付」（order.wxml 里也是 .footer-btn）
  let paid = false
  try {
    const btns = await page.$$('.footer-btn')
    for (const b of btns) {
      const t = (await b.text()) || ''
      if (/立即支付|支付/.test(t)) {
        await b.tap()
        paid = true
        note('点了「' + t.trim() + '」')
        break
      }
    }
  } catch (e) { note('支付异常 ' + String(e.message || e).slice(0, 60)) }
  rec('点了立即支付', paid)
  await sleep(3500)

  const afterPay = await api('/user/order/' + orderId, 'GET', null, tok)
  const st = (afterPay.data || {}).order || {}
  rec('支付后后端状态是 2（待接单）', Number(st.status) === 2,
    'status=' + st.status + ' statusText=' + (afterPay.data || {}).statusText)
  await shot(mp, '04-paid')

  // ---------- 4. 商家接单/派送/完成 ----------
  const sl = await api('/shop/auth/login', 'POST', { username: 'shop01', password: '123456' })
  const shopToken = (sl.data || {}).token
  rec('商家登录', !!shopToken)
  for (const [act, label] of [['accept', '接单'], ['deliver', '派送'], ['complete', '完成']]) {
    const r = await api('/shop/order/' + orderId + '/' + act, 'POST', null, shopToken)
    rec('商家' + label, r.code === 200, 'msg=' + r.msg)
  }

  const done = await api('/user/order/' + orderId, 'GET', null, tok)
  rec('订单已完成（status=5）', Number(((done.data || {}).order || {}).status) === 5,
    'status=' + ((done.data || {}).order || {}).status)
  rec('已完成订单 reviewable=true（评价入口该出现）',
    (done.data || {}).reviewable === true, 'reviewable=' + (done.data || {}).reviewable)

  // ---------- 5. 刷新详情页，点评价 ----------
  // 不能用 page.callMethod('load')：page 是提交前拿到的实例，支付后页面栈已变。
  // 用 reLaunch 到详情页重新挂载，等价于用户重新点进来。
  await mp.reLaunch('/pages/order/order?id=' + orderId)
  await sleep(3000)
  page = await mp.currentPage()
  rec('重新进入订单详情', page.path === 'pages/order/order', page.path)
  const od2 = await page.data()
  rec('页面刷新后显示已完成且可评价',
    od2.reviewable === true,
    'reviewable=' + od2.reviewable + ' statusText=' + od2.statusText)
  await shot(mp, '05-completed')

  let wentReview = false
  try {
    const btns = await page.$$('.footer-btn')
    for (const b of btns) {
      const t = (await b.text()) || ''
      if (/评价/.test(t)) {
        await b.tap()
        wentReview = true
        note('点了「' + t.trim() + '」')
        break
      }
    }
  } catch (e) { note('评价按钮异常 ' + String(e.message || e).slice(0, 60)) }
  rec('点得到评价入口', wentReview)
  await sleep(2500)

  if (wentReview) {
    const rv = await mp.currentPage()
    note('评价页 ' + rv.path)
    rec('进入评价页 pages/review/review', rv.path === 'pages/review/review', rv.path)
    await shot(mp, '06-review-form')

    // 打分：把第一道菜点满 5 星再提交（review.wxml 的 .star，data-rating 1..5）
    const rvd = await rv.data()
    note('评价页 data keys=' + Object.keys(rvd).join(','))
    try {
      const stars = await rv.$$('.star')
      note('评价页有 ' + stars.length + ' 颗星')
      if (stars.length >= 5) {
        await stars[4].tap()
        await sleep(600)
        note('点了第 5 颗星')
      }
    } catch (e) { note('点星失败 ' + String(e.message || e).slice(0, 60)) }

    let submitted2 = false
    try {
      const btns = await rv.$$('.bar-btn')
      for (const b of btns) {
        const t = (await b.text()) || ''
        if (/提交/.test(t)) {
          await b.tap()
          submitted2 = true
          note('点了「' + t.trim() + '」')
          break
        }
      }
    } catch (e) { note('提交评价异常 ' + String(e.message || e).slice(0, 60)) }
    rec('点了提交评价', submitted2)
    await sleep(3000)

    const finalOd = await api('/user/order/' + orderId, 'GET', null, tok)
    rec('后端 reviewed=true（评价真的落库了）',
      (finalOd.data || {}).reviewed === true,
      'reviewed=' + (finalOd.data || {}).reviewed)
    await shot(mp, '07-after-review')
  }

  console.log('\n=== 结果 ===')
  const bad = report.filter(r => !r.ok)
  console.log('检查 ' + report.length + ' 项，PASS ' + (report.length - bad.length) + '，FAIL ' + bad.length)
  if (bad.length) {
    console.log('\n失败项：')
    bad.forEach(b => console.log('  - ' + b.name + '  ' + (b.detail || '')))
  }
  fs.writeFileSync(path.join(OUT, 'mp-flow-report.json'), JSON.stringify(report, null, 2), 'utf8')

  await mp.disconnect()
  process.exit(bad.length ? 1 : 0)
}

main().catch(e => { console.error('脚本异常：', e); process.exit(3) })
