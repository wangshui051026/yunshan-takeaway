import http from './request'

export function login (username, password) {
  return http.post('/shop/auth/login', { username, password })
}

export function listOrders (status) {
  const params = (status === null || status === undefined) ? {} : { status }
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
