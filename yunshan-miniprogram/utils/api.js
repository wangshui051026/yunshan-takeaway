import { request } from './request'

/* ---------- 登录 ---------- */
export function sendSmsCode (phone) {
  return request('/user/auth/sms-code?phone=' + phone, { auth: false })
}

export function login (phone, code) {
  return request('/user/auth/login', {
    method: 'POST',
    data: { phone, code },
    auth: false
  })
}

/* ---------- 菜单 ---------- */
export function getMenu () {
  return request('/user/dish/menu')
}

export function getShopLocation () {
  return request('/user/dish/shop-location')
}

/* ---------- 购物车 ---------- */
export function addCart (dishId, number, flavor) {
  const data = { dishId, number }
  // 只有选了规格才带 flavor 字段，避免给无规格的菜塞空串
  if (flavor) data.flavor = flavor
  return request('/user/cart/add', { method: 'POST', data })
}

export function getCart () {
  return request('/user/cart/list')
}

export function updateCartNumber (cartId, number) {
  return request('/user/cart/number', { method: 'POST', data: { cartId, number } })
}

export function removeCartItem (cartId) {
  return request('/user/cart/' + cartId, { method: 'DELETE' })
}

/* ---------- 地址 ---------- */
export function getAddressList () {
  return request('/user/address/list')
}

export function createAddress (data) {
  return request('/user/address', { method: 'POST', data })
}

export function updateAddress (id, data) {
  return request('/user/address/' + id, { method: 'PUT', data })
}

export function deleteAddress (id) {
  return request('/user/address/' + id, { method: 'DELETE' })
}

export function setDefaultAddress (id) {
  return request('/user/address/' + id + '/default', { method: 'POST' })
}

/* ---------- 订单 ---------- */
export function submitOrder (payload) {
  return request('/user/order/submit', { method: 'POST', data: payload })
}

export function payOrder (orderId, payMethod) {
  return request('/user/order/' + orderId + '/pay', {
    method: 'POST',
    data: { payMethod: payMethod || 1 }
  })
}

export function cancelOrder (orderId) {
  return request('/user/order/' + orderId + '/cancel', { method: 'POST' })
}

export function getOrders (status) {
  const query = status ? ('?status=' + status) : ''
  return request('/user/order/list' + query)
}

export function getOrderDetail (orderId) {
  return request('/user/order/' + orderId)
}
