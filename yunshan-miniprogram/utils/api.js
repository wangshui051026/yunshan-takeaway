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

/* ---------- 优惠券（W12） ---------- */

/** 领券中心：可以领的券模板。 */
export function getCouponCenter () {
  return request('/user/coupon/center')
}

/** 领取一张券。 */
export function receiveCoupon (templateId) {
  return request('/user/coupon/receive/' + templateId, { method: 'POST' })
}

/**
 * 我的券。status：1 未使用 / 2 已使用 / 3 已过期 / 不传表示全部。
 */
export function getMyCoupons (status) {
  const query = status ? ('?status=' + status) : ''
  return request('/user/coupon/mine' + query)
}

/**
 * 结算页可用券列表。
 *
 * 传订单原价 + 涉及的分类/菜品，后端才算得准「哪些券能用」——
 * 前端自己筛会把「指定分类券」漏掉或误判。
 */
export function getUsableCoupons (amount, categoryIds, dishIds) {
  const parts = ['amount=' + amount]
  if (categoryIds && categoryIds.length) parts.push('categoryIds=' + categoryIds.join(','))
  if (dishIds && dishIds.length) parts.push('dishIds=' + dishIds.join(','))
  return request('/user/coupon/usable?' + parts.join('&'))
}

/** 试算最优券（自动选抵扣最多的那张）。 */
export function getBestCoupon (amount, categoryIds, dishIds) {
  const parts = ['amount=' + amount]
  if (categoryIds && categoryIds.length) parts.push('categoryIds=' + categoryIds.join(','))
  if (dishIds && dishIds.length) parts.push('dishIds=' + dishIds.join(','))
  return request('/user/coupon/best?' + parts.join('&'))
}

/* ---------- 积分与会员（W12） ---------- */

/** 我的积分账户：余额、累计、等级、下一级进度。 */
export function getPointsAccount () {
  return request('/user/points/account')
}

/** 积分流水。 */
export function getPointsLogs (limit) {
  return request('/user/points/logs' + (limit ? '?limit=' + limit : ''))
}

/**
 * 这单最多能用多少积分。
 *
 * 规则在后端：不能超过订单金额的 50%，且不能超过余额。
 * 前端不自己算 —— 规则会变（比如以后改成 30%），前端算就会漏改。
 */
export function getMaxUsablePoints (amount) {
  return request('/user/points/usable?orderAmount=' + amount)
}

/** 积分兑换选项。 */
export function getRedeemOptions () {
  return request('/user/points/redeem/options')
}

/** 执行兑换。 */
export function redeemPoints (optionId) {
  return request('/user/points/redeem', { method: 'POST', data: { optionId } })
}

/* ---------- 收藏与浏览（W12） ---------- */

/** 收藏/取消收藏（切换）。targetType：1 菜品 2 套餐。 */
export function toggleFavorite (targetType, targetId) {
  return request('/user/favorite/toggle', {
    method: 'POST',
    data: { targetType, targetId }
  })
}

/** 我的收藏。 */
export function getFavorites () {
  return request('/user/favorite/list')
}

/** 某目标是否已收藏。 */
export function isFavorited (targetType, targetId) {
  return request('/user/favorite/check?targetType=' + targetType + '&targetId=' + targetId)
}

/** 上报浏览（供「最近浏览」用）。 */
export function recordBrowse (targetType, targetId) {
  return request('/user/history/record', {
    method: 'POST',
    data: { targetType, targetId },
    silent: true
  })
}

/** 最近浏览。 */
export function getBrowseHistory (limit) {
  return request('/user/history/list' + (limit ? '?limit=' + limit : ''))
}

/** 清空浏览历史。 */
export function clearBrowseHistory () {
  return request('/user/history/clear', { method: 'DELETE' })
}

/* ---------- 预约（W12） ---------- */

/** 某天可预约时段及余量。 */
export function getTimeSlots (date) {
  return request('/user/reservation/slots?date=' + date)
}

/** 创建预约。 */
export function createReservation (data) {
  return request('/user/reservation', { method: 'POST', data })
}

/** 我的预约。 */
export function getMyReservations (status) {
  return request('/user/reservation/mine' + (status ? '?status=' + status : ''))
}

/** 取消预约。 */
export function cancelReservation (id) {
  return request('/user/reservation/' + id + '/cancel', { method: 'POST' })
}

/* ---------- 站内消息（W12） ---------- */

/**
 * 我的消息。
 *
 * @param {Object} [params] { type, readFlag } 都可选。
 *   type：1 订单 / 2 优惠 / 3 系统
 *   readFlag：false 只取未读
 *
 * 用对象参数而不是位置参数：原来只接 type，加 readFlag 时
 * 按位置传容易传错（`getNotifications(false)` 会被当成 type=false）。
 */
export function getNotifications (params) {
  const p = params || {}
  const qs = []
  if (p.type) qs.push('type=' + p.type)
  if (p.readFlag === false) qs.push('readFlag=false')
  return request('/user/notification/list' + (qs.length ? '?' + qs.join('&') : ''))
}

/** 未读数（角标用）。 */
export function getUnreadCount () {
  return request('/user/notification/unread-count', { silent: true })
}

/** 标记单条已读。 */
export function markNotificationRead (id) {
  return request('/user/notification/' + id + '/read', { method: 'POST' })
}

/** 全部标记已读。 */
export function markAllNotificationsRead () {
  return request('/user/notification/read-all', { method: 'POST' })
}

/* ---------- 库存（W12） ---------- */

/** 批量查菜品今日剩余（菜单页一次拿全，避免逐条请求）。 */
export function getDishStockBatch (dishIds) {
  return request('/user/stock/batch?dishIds=' + dishIds.join(','), { silent: true })
}
