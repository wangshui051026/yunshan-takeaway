/**
 * 云膳小程序模拟器走查（miniprogram-automator 驱动真模拟器）。
 *
 * 为什么需要它：tools/mp_e2e_probe.py 只能验数据链路，验不了渲染——
 * tabBar 底色、rpx 换算、字体观感、scroll-view 手感必须看真机/模拟器。
 * 这个脚本连上已开的自动化端口（cli.bat auto --auto-port 9421），
 * 程序化翻页并逐页截图，存 docs/screenshots/mp-live-*.png。
 *
 * 用法：
 *   node tools/mp_live_walk.js [--port 9421]
 */
const automator = require('../.mp-auto/node_modules/miniprogram-automator')
const fs = require('fs')
const path = require('path')

const ROOT = path.resolve(__dirname, '..')
const OUT = path.join(ROOT, 'docs', 'screenshots')

const args = process.argv.slice(2)
const portArg = args.indexOf('--port')
const PORT = portArg >= 0 ? Number(args[portArg + 1]) : 9421

const sleep = ms => new Promise(r => setTimeout(r, ms))

const report = []
function rec(name, ok, detail) {
  report.push({ name, ok, detail })
  console.log((ok ? '  PASS  ' : '  FAIL  ') + name + (detail && !ok ? '  <- ' + detail : ''))
}
function note(msg) {
  console.log('  ....  ' + msg)
}

async function shot(mp, name) {
  const file = path.join(OUT, 'mp-live-' + name + '.png')
  try {
    // 注意：0.13.0 的截图 API 在 MiniProgram 上（mp.screenshot），Page 上没有
    await mp.screenshot({ path: file })
    const kb = (fs.statSync(file).size / 1024).toFixed(0)
    note('截图 ' + path.basename(file) + ' (' + kb + 'KB)')
    return file
  } catch (e) {
    rec('截图 ' + name, false, String(e.message || e).slice(0, 120))
    return null
  }
}

/** 读 tabBar 里某个 tab 的 computedStyle（底色/文字色是要人眼确认的项） */
async function tabBarStyle(miniProgram) {
  try {
    const page = await miniProgram.currentPage()
    const el = await page.$('.weui-tabbar')
    if (!el) return null
    return await el.style()
  } catch (e) {
    return null
  }
}

async function main() {
  console.log('=== 连接模拟器 ws://127.0.0.1:' + PORT + ' ===')
  let mp
  try {
    mp = await automator.connect({ wsEndpoint: 'ws://127.0.0.1:' + PORT })
  } catch (e) {
    console.error('连接失败：' + (e.message || e))
    console.error('确认 cli.bat auto --auto-port ' + PORT + ' 还在跑')
    process.exit(2)
  }
  rec('连接自动化端口 ' + PORT, true)

  // ---------- 复位到登录页 ----------
  // 上一轮跑完会带着 token 停在别的页；不清掉登录态，后面所有断言都错位。
  // 直接清 storage 再 reLaunch 到登录页，模拟「新用户第一次打开」。
  try {
    await mp.evaluate(() => {
      wx.removeStorageSync('yunshan_user_token')
      wx.removeStorageSync('yunshan_user_name')
    })
    note('已清 storage 里的 token')
  } catch (e) {
    rec('清 storage', false, String(e.message || e).slice(0, 100))
  }
  try {
    await mp.reLaunch('/pages/login/login')
    await sleep(2000)
  } catch (e) {
    rec('reLaunch 登录页', false, String(e.message || e).slice(0, 100))
  }

  let page = await mp.currentPage()
  note('当前页面路径 ' + page.path)
  rec('启动落在登录页 pages/login/login', page.path === 'pages/login/login', page.path)
  await shot(mp, '01-login')

  // 登录页结构：手机号输入 + 验证码输入 + 获取验证码 + 进入云膳
  const loginData = await page.data()
  rec('登录页 data 有手机号/验证码字段',
    ['phone', 'code'].some(k => k in loginData),
    'keys=' + Object.keys(loginData).join(','))

  // 填手机号，点获取验证码
  try {
    const phoneInput = await page.$('input')
    await phoneInput.input('13800138000')
    note('已填手机号 13800138000')
  } catch (e) {
    rec('填手机号', false, String(e.message || e).slice(0, 100))
  }

  // 找「获取验证码」按钮
  let gotCode = false
  for (const sel of ['.send-code', '.code-btn', '.get-code', 'button']) {
    try {
      const els = await page.$$(sel)
      for (const el of els) {
        const t = (await el.text()) || ''
        if (/获取|验证码/.test(t) && !/进入/.test(t)) {
          await el.tap()
          gotCode = true
          note('点了「' + t.trim() + '」')
          break
        }
      }
    } catch (e) { /* 选择器不存在，继续 */ }
    if (gotCode) break
  }
  rec('点了获取验证码', gotCode)
  await sleep(1200)
  await shot(mp, '02-login-sms')

  // 填验证码 1234
  try {
    const inputs = await page.$$('input')
    if (inputs.length >= 2) {
      await inputs[1].input('1234')
      note('已填验证码 1234')
    } else if (inputs.length === 1) {
      await inputs[0].input('1234')
      note('只有一个输入框，填了 1234')
    }
  } catch (e) {
    rec('填验证码', false, String(e.message || e).slice(0, 100))
  }

  // 点「进入云膳」登录
  let loggedIn = false
  for (const sel of ['.btn', '.login-btn', 'button']) {
    try {
      const els = await page.$$(sel)
      for (const el of els) {
        const t = (await el.text()) || ''
        if (/进入|登录/.test(t)) {
          await el.tap()
          loggedIn = true
          note('点了「' + t.trim() + '」')
          break
        }
      }
    } catch (e) {}
    if (loggedIn) break
  }
  rec('点了登录按钮', loggedIn)
  await sleep(3000)

  page = await mp.currentPage()
  note('登录后页面 ' + page.path)
  rec('登录成功进入菜单页 pages/menu/menu', page.path === 'pages/menu/menu', page.path)
  await shot(mp, '03-menu')

  // ---------- 菜单页检查 ----------
  if (page.path === 'pages/menu/menu') {
    const d = await page.data()
    rec('菜单页有 categories 且非空', Array.isArray(d.categories) && d.categories.length > 0,
      'len=' + (d.categories || []).length)
    rec('菜单页有门店信息 shop.distanceKm', !!(d.shop && d.shop.distanceKm),
      JSON.stringify(d.shop || {}).slice(0, 120))
    const cur = d.current || {}
    const items = cur.items || []
    rec('当前分类有菜品/套餐混排', items.length > 0, 'items=' + items.length)
    const kinds = {}
    items.forEach(i => { kinds[i.kind] = (kinds[i.kind] || 0) + 1 })
    note('菜品构成 ' + JSON.stringify(kinds))

    // tabBar 底色（坑 #12 的待确认项）
    const tb = await tabBarStyle(mp)
    if (tb) {
      note('tabBar style ' + JSON.stringify(tb).slice(0, 200))
      const bg = (tb.backgroundColor || tb['background-color'] || '').toLowerCase()
      const rgb = bg.match(/rgb\((\d+),\s*(\d+),\s*(\d+)\)/)
      if (rgb) {
        const [r, g, b] = [+rgb[1], +rgb[2], +rgb[3]]
        // #faf7f2 = (250,247,242)
        const near = Math.abs(r - 250) < 12 && Math.abs(g - 247) < 12 && Math.abs(b - 242) < 12
        rec('tabBar 底色是设计稿的 #faf7f2（不是默认灰）', near, 'bg=' + bg)
      } else {
        rec('tabBar 底色读到了具体值', !!bg, 'bg=' + bg)
      }
    } else {
      note('tabBar 节点未取到（自定义 tabBar 或选择器不同），看截图确认')
    }

    // 切分类
    try {
      const cats = await page.$$('.cat')
      if (cats.length > 1) {
        await cats[1].tap()
        await sleep(800)
        const d2 = await page.data()
        rec('切换分类后 activeIndex 变化', d2.activeIndex === 1, 'activeIndex=' + d2.activeIndex)
        await shot(mp, '04-menu-cat2')
      }
    } catch (e) {
      rec('切换分类', false, String(e.message || e).slice(0, 100))
    }

    // 点第一个套餐进详情
    try {
      const meals = await page.$$('.dish.is-setmeal')
      if (meals.length) {
        await meals[0].tap()
        await sleep(2000)
        const p2 = await mp.currentPage()
        rec('套餐卡片能进详情页 pages/setmeal/setmeal', p2.path === 'pages/setmeal/setmeal', p2.path)
        await shot(mp, '05-setmeal')
        await mp.navigateBack()
        await sleep(1200)
      } else {
        note('当前分类没有套餐卡片')
      }
    } catch (e) {
      rec('套餐详情跳转', false, String(e.message || e).slice(0, 100))
    }

    // 点有规格的菜进详情：先切回第一个分类（本店热销里有带口味的菜）
    try {
      page = await mp.currentPage()
      const cats = await page.$$('.cat')
      if (cats.length) {
        await cats[0].tap()
        await sleep(900)
      }
      const specBtn = await page.$('.spec-btn')
      if (specBtn) {
        await specBtn.tap()
        await sleep(2000)
        const p3 = await mp.currentPage()
        rec('「选规格」能进菜品详情 pages/dish/dish', p3.path === 'pages/dish/dish', p3.path)
        const dd = await p3.data()
        // 页面里的字段叫 flavorGroups（dish.js 把后端 flavors 映射成 flavorGroups），
        // 不是 flavors —— 写错字段名会把「有口味」误判成空。
        rec('菜品详情有 flavorGroups（口味分组，dish.js 的读法）',
          Array.isArray(dd.flavorGroups) && dd.flavorGroups.length > 0,
          'flavorGroups=' + JSON.stringify(dd.flavorGroups || []).slice(0, 200))
        if (Array.isArray(dd.flavorGroups) && dd.flavorGroups.length) {
          const f = dd.flavorGroups[0]
          rec('口味分组带 name 与可选项',
            !!f.name && Array.isArray(f.values) && f.values.length > 0,
            JSON.stringify(f).slice(0, 200))
          // 选一个口味，确认 flavorText 能拼出来并随下单传走
          try {
            const opts = await p3.$$('.flavor-item, .opt, .flavor-value')
            if (opts.length) {
              await opts[0].tap()
              await sleep(600)
              const dd2 = await p3.data()
              rec('点口味后 flavorText 被拼出来（下单要带）',
                typeof dd2.flavorText === 'string' && dd2.flavorText.length > 0,
                'flavorText=' + JSON.stringify(dd2.flavorText))
            }
          } catch (e) {
            note('口味选项选择器未命中，看截图确认')
          }
        }
        await shot(mp, '06-dish-flavor')
        await mp.navigateBack()
        await sleep(1200)
      } else {
        note('本店热销里也没找到「选规格」按钮')
      }
    } catch (e) {
      rec('菜品详情跳转', false, String(e.message || e).slice(0, 100))
    }

    // 加购 + 看购物车条
    try {
      page = await mp.currentPage()
      const add = await page.$('.add')
      if (add) {
        await add.tap()
        await sleep(1500)
        const d3 = await page.data()
        rec('点「＋」加购后购物车数字变正',
          (d3.cart && d3.cart.totalNumber > 0),
          'cart=' + JSON.stringify(d3.cart || {}))
        rec('购物车金额能算成两位小数',
          /^\d+\.\d{2}$/.test((d3.cart || {}).totalAmountText || ''),
          'totalAmountText=' + (d3.cart || {}).totalAmountText)
        await shot(mp, '07-menu-added')
      }
    } catch (e) {
      rec('加购', false, String(e.message || e).slice(0, 100))
    }
  }

  // ---------- 购物车 tab ----------
  try {
    await mp.switchTab('/pages/cart/cart')
    await sleep(2000)
    let p = await mp.currentPage()
    rec('切到购物车 tab', p.path === 'pages/cart/cart', p.path)
    const cd = await p.data()
    rec('购物车页有 items', Array.isArray(cd.items) && cd.items.length > 0,
      'len=' + (cd.items || []).length)
    rec('购物车页有默认地址（下单前置）', !!(cd.address && cd.address.id),
      JSON.stringify(cd.address || {}).slice(0, 100))
    await shot(mp, '08-cart')
  } catch (e) {
    rec('购物车 tab', false, String(e.message || e).slice(0, 120))
  }

  // ---------- 订单 tab ----------
  try {
    await mp.switchTab('/pages/orders/orders')
    await sleep(2000)
    let p = await mp.currentPage()
    rec('切到订单 tab', p.path === 'pages/orders/orders', p.path)
    const od = await p.data()
    rec('订单页有列表数据', Array.isArray(od.list) && od.list.length > 0,
      'len=' + (od.list || []).length)
    await shot(mp, '09-orders')
  } catch (e) {
    rec('订单 tab', false, String(e.message || e).slice(0, 120))
  }

  // ---------- 订单详情：点第一条 ----------
  try {
    let p = await mp.currentPage()
    const rows = await p.$$('.order-card, .order, .card')
    if (rows.length) {
      await rows[0].tap()
      await sleep(2000)
      const p2 = await mp.currentPage()
      rec('订单卡片能进详情 pages/order/order', p2.path === 'pages/order/order', p2.path)
      await shot(mp, '10-order-detail')
      await mp.navigateBack()
      await sleep(1200)
    } else {
      note('没匹配到订单卡片选择器')
    }
  } catch (e) {
    rec('订单详情', false, String(e.message || e).slice(0, 120))
  }

  // ---------- 地址页 ----------
  try {
    await mp.navigateTo('/pages/address/address')
    await sleep(1800)
    let p = await mp.currentPage()
    rec('地址页能打开 pages/address/address', p.path === 'pages/address/address', p.path)
    await shot(mp, '11-address')
    await mp.navigateBack()
    await sleep(1000)
  } catch (e) {
    rec('地址页', false, String(e.message || e).slice(0, 120))
  }

  // ---------- 控制台错误 ----------
  console.log('\n=== 结果 ===')
  const bad = report.filter(r => !r.ok)
  console.log('检查 ' + report.length + ' 项，PASS ' + (report.length - bad.length) + '，FAIL ' + bad.length)
  if (bad.length) {
    console.log('\n失败项：')
    bad.forEach(b => console.log('  - ' + b.name + '  ' + (b.detail || '')))
  }
  fs.writeFileSync(path.join(OUT, 'mp-live-report.json'),
    JSON.stringify(report, null, 2), 'utf8')

  await mp.disconnect()
  process.exit(bad.length ? 1 : 0)
}

main().catch(e => {
  console.error('脚本异常：', e)
  process.exit(3)
})
