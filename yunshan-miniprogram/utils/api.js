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

/** 套餐详情：含内含清单、原价与优惠额（菜单里已经带 dishKinds，详情才需要这个）。 */
export function getSetmealDetail (id) {
  return request('/user/setmeal/' + id)
}

/* ---------- 购物车 ---------- */
/**
 * 加购物车。dishId 与 setmealId 二选一 —— 后端会拒「两个都传」和「都不传」，
 * 前端只负责按入口传对的那个，不做兜底猜测。
 */
export function addCart (dishId, number, flavor) {
  const data = { dishId, number }
  // 只有选了规格才带 flavor 字段，避免给无规格的菜塞空串
  if (flavor) data.flavor = flavor
  return request('/user/cart/add', { method: 'POST', data })
}

/** 加套餐：套餐不带口味，只传 id 与份数。 */
export function addSetmealCart (setmealId, number) {
  return request('/user/cart/add', {
    method: 'POST',
    data: { setmealId, number }
  })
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

/**
 * 我的订单（游标分页）。
 *
 * 原来的 `/order/list` 一次性返回最多 200 条，第 201 笔之后的老订单会静默消失。
 * 现在返回 `{items, nextCursor, hasMore}`：首次不传 cursor，之后把上一页的
 * nextCursor 原样带回来 —— 前端不要解析游标内容。
 */
export function getOrders (status, cursor, size) {
  const parts = []
  if (status) parts.push('status=' + status)
  if (cursor) parts.push('cursor=' + encodeURIComponent(cursor))
  if (size) parts.push('size=' + size)
  const query = parts.length ? ('?' + parts.join('&')) : ''
  return request('/user/order/list' + query)
}

export function getOrderDetail (orderId) {
  return request('/user/order/' + orderId)
}

/** 提交整单评价：items 里每项是 { dishId, rating, content }。 */
export function submitReview (orderId, items) {
  return request('/user/order/' + orderId + '/review', {
    method: 'POST',
    data: { items }
  })
}
