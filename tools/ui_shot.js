/**
 * 用 CDP 驱动 headless Chrome 给 Web 端截图（可带登录态）。
 *
 * 为什么需要：这些后台页面都要登录才能看到，`chrome --screenshot` 没法注入 token。
 * 这个脚本先开 CDP 会话、注入 localStorage 里的 token，再导航并截图。
 *
 * 用法：
 *   node tools/ui_shot.js --url http://localhost:8081 --token xxx --out .ui-shots/a.png [--path /orders] [--wait 2500]
 */
const fs = require('fs')
const path = require('path')
const http = require('http')
const { spawn } = require('child_process')

const CHROME = 'C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe'
const WS = require('../.mp-auto/node_modules/ws')

function arg(name, def) {
  const i = process.argv.indexOf('--' + name)
  return i >= 0 ? process.argv[i + 1] : def
}

const URL_BASE = arg('url', 'http://localhost:8081')
const TOKEN = arg('token', '')
const OUT = arg('out', '.ui-shots/shot.png')
const ROUTE = arg('path', '/')
const WAIT = Number(arg('wait', '2800'))
const WIDTH = Number(arg('width', '1440'))
const HEIGHT = Number(arg('height', '900'))
const TOKEN_KEY = arg('tokenKey', 'yunshan_shop_token')
const NAME_KEY = arg('nameKey', 'yunshan_shop_name')

function cdpGet(port, p) {
  return new Promise((resolve, reject) => {
    http.get({ host: '127.0.0.1', port, path: p }, res => {
      let b = ''
      res.on('data', d => (b += d))
      res.on('end', () => {
        try { resolve(JSON.parse(b)) } catch (e) { reject(e) }
      })
    }).on('error', reject)
  })
}

const sleep = ms => new Promise(r => setTimeout(r, ms))

async function main() {
  const port = 9300 + Math.floor(Math.random() * 200)
  const userDir = path.join(process.env.TEMP || '.', 'cdp-shot-' + port)

  const chrome = spawn(CHROME, [
    '--headless=new',
    '--disable-gpu',
    '--hide-scrollbars',
    '--no-first-run',
    '--no-default-browser-check',
    `--remote-debugging-port=${port}`,
    `--user-data-dir=${userDir}`,
    `--window-size=${WIDTH},${HEIGHT}`,
    'about:blank'
  ], { stdio: 'ignore' })

  // 等 CDP 端口就绪
  let target = null
  for (let i = 0; i < 60; i++) {
    await sleep(250)
    try {
      const list = await cdpGet(port, '/json/list')
      target = list.find(t => t.type === 'page')
      if (target) break
    } catch (e) { /* 还没起来 */ }
  }
  if (!target) {
    chrome.kill()
    throw new Error('CDP 端口没起来: ' + port)
  }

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
      const p = pending.get(msg.id)
      pending.delete(msg.id)
      msg.error ? p.reject(new Error(JSON.stringify(msg.error))) : p.resolve(msg.result)
    }
  })

  await new Promise(r => ws.on('open', r))

  await send('Page.enable')
  await send('Runtime.enable')

  // 先访问一次 origin，才能写 localStorage
  await send('Page.navigate', { url: URL_BASE })
  await sleep(1200)

  if (TOKEN) {
    const expr = `localStorage.setItem(${JSON.stringify(TOKEN_KEY)}, ${JSON.stringify(TOKEN)});
                  localStorage.setItem(${JSON.stringify(NAME_KEY)}, '店长');
                  'ok'`
    await send('Runtime.evaluate', { expression: expr })
  }

  // 再导航到目标路由。
  // 注意：写入 token 后**必须重新导航**，否则页面已经跑完 mounted、
  // 首次请求带着空 token 发出去，会闪一条 400/401 的 toast，
  // 截图上就留下一条假的错误提示（曾误判成产品 bug）。
  await send('Page.navigate', { url: 'about:blank' })
  await sleep(300)
  const full = URL_BASE.replace(/\/$/, '') + ROUTE
  await send('Page.navigate', { url: full })
  await sleep(WAIT)

  const shot = await send('Page.captureScreenshot', { format: 'png', captureBeyondViewport: false })
  const outPath = path.resolve(OUT)
  fs.mkdirSync(path.dirname(outPath), { recursive: true })
  fs.writeFileSync(outPath, Buffer.from(shot.data, 'base64'))
  console.log('saved ' + outPath + ' (' + Math.round(fs.statSync(outPath).size / 1024) + 'KB)')

  ws.close()
  chrome.kill()
  await sleep(300)
  try { fs.rmSync(userDir, { recursive: true, force: true }) } catch (e) {}
}

main().catch(e => {
  console.error('FAIL ' + e.message)
  process.exit(1)
})
