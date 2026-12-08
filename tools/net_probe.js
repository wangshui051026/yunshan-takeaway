/**
 * 抓取页面加载期间的所有 XHR/fetch，把非 2xx 的请求打出来。
 *
 * 为什么需要：截图上的 toast 只说「服务异常（400）」，看不出是哪个请求。
 * 用 CDP 的 Network 域订阅 requestWillBeSent / responseReceived，
 * 就能把 URL、状态码、响应体一起抓下来。
 *
 * 用法：
 *   node tools/net_probe.js --url http://localhost:8081 --token xxx --path "/#/orders"
 */
const http = require('http')
const fs = require('fs')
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
const OUT = arg('out', '')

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
  const port = 9500 + Math.floor(Math.random() * 200)
  const userDir = path.join(process.env.TEMP || '.', 'netprobe-' + port)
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

  const reqs = new Map()   // requestId -> {url, method}
  const bad = []           // 非 2xx

  ws.on('message', raw => {
    const msg = JSON.parse(raw)
    if (msg.id && pending.has(msg.id)) {
      const p = pending.get(msg.id); pending.delete(msg.id)
      msg.error ? p.reject(new Error(JSON.stringify(msg.error))) : p.resolve(msg.result)
      return
    }
    if (msg.method === 'Network.requestWillBeSent') {
      reqs.set(msg.params.requestId, {
        url: msg.params.request.url,
        method: msg.params.request.method,
        postData: msg.params.request.postData
      })
    }
    if (msg.method === 'Network.responseReceived') {
      const { requestId, response } = msg.params
      const r = reqs.get(requestId) || {}
      if (response.status >= 400) {
        bad.push({ status: response.status, url: response.url, method: r.method, postData: r.postData })
      }
    }
  })

  await new Promise(r => ws.on('open', r))
  await send('Page.enable')
  await send('Network.enable')
  await send('Runtime.enable')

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

  // 取页面里最后的 toast 文案（确认是不是同一条）
  const toast = await send('Runtime.evaluate', {
    expression: `(document.querySelector('.toast, .toast-host, [class*="toast"]') || {}).innerText || ''`,
    returnByValue: true
  })

  console.log('=== 非 2xx 请求 ===')
  if (!bad.length) {
    console.log('(无)')
  } else {
    bad.forEach(b => {
      console.log(`${b.status}  ${b.method}  ${b.url}`)
      if (b.postData) console.log('      body: ' + b.postData.slice(0, 200))
    })
  }
  console.log('\n=== 页面 toast ===')
  console.log((toast.result && toast.result.value) || '(无)')

  if (OUT) {
    const shot = await send('Page.captureScreenshot', { format: 'png' })
    fs.mkdirSync(path.dirname(path.resolve(OUT)), { recursive: true })
    fs.writeFileSync(path.resolve(OUT), Buffer.from(shot.data, 'base64'))
    console.log('\nshot -> ' + path.resolve(OUT))
  }

  ws.close(); chrome.kill(); await sleep(300)
  try { fs.rmSync(userDir, { recursive: true, force: true }) } catch (e) {}
}

main().catch(e => { console.error('FAIL ' + e.message); process.exit(1) })
