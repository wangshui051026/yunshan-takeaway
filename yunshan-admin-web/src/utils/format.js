/** 金额：千分位 + 两位小数 */
export function money (value) {
  const num = Number(value)
  if (isNaN(num)) return '0.00'
  return num.toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
}

/** 紧凑金额：超过一万用「1.2万」，用于 KPI */
export function moneyCompact (value) {
  const num = Number(value)
  if (isNaN(num)) return '0'
  if (Math.abs(num) >= 10000) {
    return (num / 10000).toFixed(1).replace(/\.0$/, '') + '万'
  }
  // 一万以下保留两位：金额 KPI 显示「¥44」会被读成 44 元整，¥44.00 才是准确读数
  return num.toFixed(2)
}

function pad (n) {
  return n < 10 ? '0' + n : String(n)
}

function toDate (value) {
  if (!value) return null
  if (value instanceof Date) return value
  // 后端可能返回 "2026-11-26T10:58:50" 或 "2026-11-26 10:58:50"
  const normalized = String(value).replace('T', ' ')
  const date = new Date(normalized.replace(/-/g, '/'))
  return isNaN(date.getTime()) ? null : date
}

/** 下单时间：今天只显示时分，跨天带月日 */
export function orderTime (value) {
  const date = toDate(value)
  if (!date) return '—'
  const now = new Date()
  const sameDay = date.toDateString() === now.toDateString()
  return sameDay
    ? pad(date.getHours()) + ':' + pad(date.getMinutes())
    : pad(date.getMonth() + 1) + '-' + pad(date.getDate()) + ' ' + pad(date.getHours()) + ':' + pad(date.getMinutes())
}

/** 完整时间：MM-DD HH:mm:ss */
export function timeFull (value) {
  const date = toDate(value)
  if (!date) return '—'
  return pad(date.getMonth() + 1) + '-' + pad(date.getDate()) + ' '
    + pad(date.getHours()) + ':' + pad(date.getMinutes()) + ':' + pad(date.getSeconds())
}

/** 相对时间：刚刚 / 3 分钟前 / 2 小时前 */
export function fromNow (value) {
  const date = toDate(value)
  if (!date) return '—'
  const diff = Date.now() - date.getTime()
  if (diff < 60 * 1000) return '刚刚'
  if (diff < 60 * 60 * 1000) return Math.floor(diff / 60000) + ' 分钟前'
  if (diff < 24 * 60 * 60 * 1000) return Math.floor(diff / 3600000) + ' 小时前'
  return Math.floor(diff / 86400000) + ' 天前'
}

export function isToday (value) {
  const date = toDate(value)
  if (!date) return false
  return date.toDateString() === new Date().toDateString()
}

/** 页头日期：2026 年 11 月 26 日 · 周四 */
export function todayLabel () {
  const now = new Date()
  const weekdays = ['周日', '周一', '周二', '周三', '周四', '周五', '周六']
  return now.getFullYear() + ' 年 ' + (now.getMonth() + 1) + ' 月 ' + now.getDate() + ' 日 · ' + weekdays[now.getDay()]
}

/** 时钟：10:58:50 */
export function clock (value) {
  const date = value ? toDate(value) : new Date()
  if (!date) return '—'
  return pad(date.getHours()) + ':' + pad(date.getMinutes()) + ':' + pad(date.getSeconds())
}

/** 订单号后 6 位，移动端窄屏用 */
export function tailNumber (number) {
  if (!number) return '—'
  return String(number).slice(-6)
}
