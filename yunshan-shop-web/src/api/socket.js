import { TOKEN_KEY } from './request'

/**
 * 商家端来单长连接。
 *
 * 设计要点：
 * - 令牌走 query（浏览器无法给 WebSocket 加 header），服务端按 shop 受众校验；
 * - 断线指数退避重连（1s→2s→4s→8s→15s 封顶），页面隐藏时不重连，回来立刻补；
 * - 25 秒 ping 一次：nginx 默认 60s 空闲会断，心跳比"猜什么时候断"可靠；
 * - 所有异常只上报状态，不抛给调用方——推送是增强项，不能影响列表本身。
 */
export function createShopSocket ({ onMessage, onStatus }) {
  const token = localStorage.getItem(TOKEN_KEY)
  let socket = null
  let retry = 0
  let closedByUser = false
  let pingTimer = null
  let retryTimer = null

  function emit (status) {
    if (onStatus) onStatus(status)
  }

  function url () {
    const scheme = window.location.protocol === 'https:' ? 'wss' : 'ws'
    return scheme + '://' + window.location.host + '/ws/shop?token=' + encodeURIComponent(token || '')
  }

  function startPing () {
    stopPing()
    pingTimer = setInterval(() => {
      if (socket && socket.readyState === WebSocket.OPEN) {
        socket.send('ping')
      }
    }, 25000)
  }

  function stopPing () {
    if (pingTimer) {
      clearInterval(pingTimer)
      pingTimer = null
    }
  }

  function scheduleRetry () {
    if (closedByUser) return
    if (document.hidden) {
      // 页签不可见时不重连，避免后台标签反复打扰服务端
      emit('paused')
      return
    }
    const delay = Math.min(15000, 1000 * Math.pow(2, retry))
    retry += 1
    emit('offline')
    retryTimer = setTimeout(connect, delay)
  }

  function connect () {
    if (closedByUser || !token) return
    if (retryTimer) {
      clearTimeout(retryTimer)
      retryTimer = null
    }
    emit('connecting')
    try {
      socket = new WebSocket(url())
    } catch (e) {
      scheduleRetry()
      return
    }

    socket.onopen = () => {
      retry = 0
      emit('online')
      startPing()
    }

    socket.onmessage = event => {
      if (event.data === 'pong') return
      let payload
      try {
        payload = JSON.parse(event.data)
      } catch (e) {
        return
      }
      if (payload.type === 'connected') {
        emit('online')
        return
      }
      if (onMessage) onMessage(payload)
    }

    socket.onclose = () => {
      stopPing()
      socket = null
      scheduleRetry()
    }

    socket.onerror = () => {
      // onerror 后一定跟 onclose，这里只做静默处理，避免重复排重连
      if (socket) {
        try { socket.close() } catch (e) {}
      }
    }
  }

  function resume () {
    if (closedByUser) return
    if (!socket) {
      retry = 0
      connect()
    }
  }

  connect()

  return {
    close () {
      closedByUser = true
      stopPing()
      if (retryTimer) {
        clearTimeout(retryTimer)
        retryTimer = null
      }
      if (socket) {
        try { socket.close() } catch (e) {}
        socket = null
      }
    },
    resume
  }
}
