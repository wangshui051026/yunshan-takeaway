import http from './request'

export function login (username, password) {
  return http.post('/shop/auth/login', { username, password })
}

/**
 * 订单列表（游标分页）。
 *
 * 为什么要改成对象参数：原来的签名是 `listOrders(status)`，只接受一个状态字符串。
 * 调用方想传 size 时只能写成 `listOrders({ size: 50 })` —— 那个对象被当成 status，
 * axios 序列化出 `status[size]=50&status[size]=50`（数组形式），后端解析失败返回 400。
 * 表现是首屏一条「服务异常（400）」toast，而列表其实能正常显示，
 * 所以很容易被当成噪音忽略。
 *
 * @param {Object} opts
 * @param {string|number|null} opts.status  订单状态；不传表示全部
 * @param {number|null}        opts.size    每页条数（后端上限 50）
 * @param {string|null}        opts.cursor  游标（上一页的 nextCursor）
 */
export function listOrders (opts = {}) {
  const params = {}
  if (opts.status !== null && opts.status !== undefined && opts.status !== '') {
    params.status = opts.status
  }
  if (opts.size) params.size = opts.size
  if (opts.cursor) params.cursor = opts.cursor
  return http.get('/shop/order/list', { params })
}

export function orderDetail (id) {
  return http.get(`/shop/order/${id}`)
}

export function acceptOrder (id) {
  return http.post(`/shop/order/${id}/accept`)
}

export function rejectOrder (id, reason) {
  return http.post(`/shop/order/${id}/reject`, null, { params: { reason } })
}

export function refundOrder (id, reason) {
  return http.post(`/shop/order/${id}/refund`, null, { params: { reason } })
}

export function deliverOrder (id) {
  return http.post(`/shop/order/${id}/deliver`)
}

export function completeOrder (id) {
  return http.post(`/shop/order/${id}/complete`)
}
