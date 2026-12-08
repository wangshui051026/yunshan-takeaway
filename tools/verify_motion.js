/**
 * 验证动效是否真的挂在渲染后的 DOM 上。
 *
 * 为什么需要：加了个 CSS 类，构建能过，不代表它真的出现在渲染结果里。
 * 常见的失效原因：
 *   - 类名拼错（.ys-hbar vs .ys-hbar-grow）
 *   - 被 scoped CSS 覆盖
 *   - 模板里 :class 表达式写错，Vue 静默当 false
 *   - 元素根本没渲染（v-if 分支没进）
 *
 * 这个脚本用 CDP 打开真实页面，把目标元素的实际 class 和 computedStyle 打出来。
 *
 * 用法：
 *   node tools/verify_motion.js --url http://localhost:8081 --token xxx --path "/#/stats"
 */
const http = require('http')
const path = require('path')
const { spawn } = require('child_process')
const WS = require('../.mp-auto/node_modules/ws')

const CHROME = 'C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe'

function arg (name, def) {
  const i = process.argv.indexOf('--' + name)
  return i >= 0 ? process.argv[i + 1] : def
}

const URL_BASE = arg('url', 'http://localhost:8081')
const TOKEN = arg('token', '')
const TOKEN_KEY = arg('tokenKey', 'yunshan_shop_token')
const NAME_KEY = arg('nameKey', 'yunshan_shop_name')
const ROUTE = arg('path', '/')
const WAIT = Number(arg('wait', '4000'))

function cdpGet (port, p) {
  return new Promise((resolve, reject) => {
    http.get({ host: '127.0.0.1', port, path: p }, res => {
      let b = ''
      res.on('data', d => (b += d))
      res.on('end', () => { try { resolve(JSON.parse(b)) } catch (e) { reject(e) } })
    }).on('error', reject)
  })
}

const sleep = ms => new Promise(r => setTimeout(r, ms))

async function main () {
  const port = 9700 + Math.floor(Math.random() * 200)
  const userDir = path.join(process.env.TEMP || '.', 'motion-' + port)
  const chrome = spawn(CHROME, [
    '--headless=new', '--disable-gpu', '--hide-scrollbars', '--no-first-run',
    `--remote-debugging-port=${port}`, `--user-data-dir=${userDir}`,
    '--window-size=1440,900', 'about:blank'
  ], { stdio: 'ignore' })

  let target = null
  for (let i = 0; i < 60; i++) {
    await sleep(250)
    try {
      const list = await cdpGet(port, '/json/list')
      target = list.find(t => t.type === 'page')
      if (target) break
    } catch (e) {}
  }
  if (!target) { chrome.kill(); throw new Error('CDP 未就绪') }

  const ws = new WS(target.webSocketDebuggerUrl)
  let id = 0
  const pending = new Map()
  const send = (method, params) => new Promise((resolve, reject) => {
    const mid = ++id
    pending.set(mid, { resolve, reject })
    ws.send(JSON.stringify({ id: mid, method, params: params || {} }))
  })
  ws.on('message', raw => {
    const msg = JSON.parse(raw)
    if (msg.id && pending.has(msg.id)) {
      const p = pending.get(msg.id); pending.delete(msg.id)
      msg.error ? p.reject(new Error(JSON.stringify(msg.error))) : p.resolve(msg.result)
    }
  })
  await new Promise(r => ws.on('open', r))

  await send('Page.enable')
  await send('Runtime.enable')

  // 关键：无头 Chrome 默认把 prefers-reduced-motion 报成 reduce，
  // 导致所有动画都被无障碍规则关掉，看起来像「动效没生效」。
  // 先显式改成 no-preference，才是真实用户的默认体验。
  await send('Emulation.setEmulatedMedia', {
    features: [{ name: 'prefers-reduced-motion', value: 'no-preference' }]
  })

  await send('Page.navigate', { url: URL_BASE })
  await sleep(1200)
  if (TOKEN) {
    await send('Runtime.evaluate', {
      expression: `localStorage.setItem(${JSON.stringify(TOKEN_KEY)}, ${JSON.stringify(TOKEN)});
                   localStorage.setItem(${JSON.stringify(NAME_KEY)}, '店长'); 'ok'`
    })
  }
  await send('Page.navigate', { url: 'about:blank' })
  await sleep(300)
  await send('Page.navigate', { url: URL_BASE.replace(/\/$/, '') + ROUTE })
  await sleep(WAIT)

  // 探测：目标选择器是否存在、带哪些类、computedStyle 的 animation 是什么
  const expr = `
    (function () {
      const targets = [
        { name: '排行条 ys-hbar',   sel: '.rank-fill' },
        { name: '骨架屏容器',        sel: '.ys-skeleton, .skeleton-list' },
        { name: '订单行',            sel: '.row' },
        { name: '主按钮',            sel: '.btn-primary, .footer-btn' }
      ];
      return targets.map(t => {
        const el = document.querySelector(t.sel);
        if (!el) return { name: t.name, found: false };
        const cs = getComputedStyle(el);
        return {
          name: t.name,
          found: true,
          cls: el.className,
          animationName: cs.animationName,
          animationDuration: cs.animationDuration,
          transform: cs.transform,
          transition: cs.transitionProperty + ' ' + cs.transitionDuration
        };
      });
    })()
  `
  const res = await send('Runtime.evaluate', { expression: expr, returnByValue: true })
  const rows = (res.result && res.result.value) || []

  console.log('=== 动效挂载检查 (' + ROUTE + ') ===')
  rows.forEach(r => {
    if (!r.found) { console.log(`  MISS  ${r.name}`); return }
    const hasAnim = r.animationName && r.animationName !== 'none'
    console.log(`  ${hasAnim ? 'ANIM ' : '  -  '} ${r.name}`)
    console.log(`         class="${r.cls}"`)
    console.log(`         animation=${r.animationName} ${r.animationDuration}`)
  })

  // 反向检查：prefers-reduced-motion 下动画是否被关掉
  await send('Emulation.setEmulatedMedia', {
    features: [{ name: 'prefers-reduced-motion', value: 'reduce' }]
  })
  await sleep(400)
  const res2 = await send('Runtime.evaluate', {
    expression: `(function(){
      const el = document.querySelector('.rank-fill');
      if (!el) return 'no-el';
      const cs = getComputedStyle(el);
      return cs.animationName + ' / ' + cs.animationDuration;
    })()`,
    returnByValue: true
  })
  console.log('\n=== 减少动效模式（prefers-reduced-motion: reduce）===')
  console.log('  .rank-fill animation=' + (res2.result && res2.result.value))

  ws.close(); chrome.kill(); await sleep(300)
  try { require('fs').rmSync(userDir, { recursive: true, force: true }) } catch (e) {}
}

main().catch(e => { console.error('FAIL ' + e.message); process.exit(1) })
