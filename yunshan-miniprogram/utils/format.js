const STATUS_MAP = {
  1: { text: '待付款', cls: 'pill-warn' },
  2: { text: '待接单', cls: 'pill-warn' },
  3: { text: '已接单', cls: 'pill-info' },
  4: { text: '派送中', cls: 'pill-dark' },
  5: { text: '已完成', cls: 'pill-ok' },
  6: { text: '已取消', cls: 'pill-neutral' },
  7: { text: '已退款', cls: 'pill-danger' }
}

export function statusText (status) {
  const item = STATUS_MAP[Number(status)]
  return item ? item.text : ('状态' + status)
}

export function statusClass (status) {
  const item = STATUS_MAP[Number(status)]
  return item ? item.cls : 'pill-neutral'
}

export function money (value) {
  const num = Number(value)
  if (isNaN(num)) return '0.00'
  return num.toFixed(2)
}

function toDate (value) {
  if (!value) return null
  const normalized = String(value).replace('T', ' ').replace(/-/g, '/')
  const date = new Date(normalized)
  return isNaN(date.getTime()) ? null : date
}

function pad (n) {
  return n < 10 ? '0' + n : String(n)
}

export function timeText (value) {
  const date = toDate(value)
  if (!date) return '—'
  const now = new Date()
  const sameDay = date.toDateString() === now.toDateString()
  const time = pad(date.getHours()) + ':' + pad(date.getMinutes())
  return sameDay ? time : (pad(date.getMonth() + 1) + '-' + pad(date.getDate()) + ' ' + time)
}

export function timeFull (value) {
  const date = toDate(value)
  if (!date) return '—'
  return pad(date.getMonth() + 1) + '-' + pad(date.getDate()) + ' '
    + pad(date.getHours()) + ':' + pad(date.getMinutes())
}
