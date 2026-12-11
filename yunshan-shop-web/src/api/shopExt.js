import http from './request'

// ====================================================================
// 优惠券（W12）
//
// 分两个视角：
//   - 模板（template）：商家发行什么券
//   - 券实例（coupon）：顾客领走的券，商家侧只看统计
// ====================================================================

/** 券模板列表。params: { status, keyword } */
export function listCouponTemplates (params) {
  return http.get('/shop/coupon/template/list', { params })
}

/** 新增券模板。 */
export function createCouponTemplate (data) {
  return http.post('/shop/coupon/template', data)
}

/** 编辑券模板。 */
export function updateCouponTemplate (id, data) {
  return http.put(`/shop/coupon/template/${id}`, data)
}

/** 启用/停用。 */
export function setCouponTemplateStatus (id, value) {
  return http.post(`/shop/coupon/template/${id}/status`, null, { params: { value } })
}

/** 删除券模板（已发放且未过期的会拒绝，理由是顾客手里还有券）。 */
export function deleteCouponTemplate (id) {
  return http.delete(`/shop/coupon/template/${id}`)
}

/**
 * 券统计（发行量 / 领取量 / 使用量 / 核销率 / 总抵扣金额）。
 * 商家要在券列表页顶部看到这几个数，才判断得出「这批券值不值」。
 */
export function couponStats () {
  return http.get('/shop/coupon/stats')
}

// ====================================================================
// 库存与沽清（W12）
// ====================================================================

/** 某天库存列表。params: { date } */
export function listStock (params) {
  return http.get('/shop/stock/list', { params })
}

/** 库存总览：在售数 / 沽清数 / 低库存预警数 / 今日总销量。 */
export function stockOverview (date) {
  return http.get('/shop/stock/overview', { params: { date } })
}

/** 设置当日库存总量。 */
export function setStock (data) {
  return http.post('/shop/stock/set', data)
}

/** 沽清（卖完了）。 */
export function soldoutDish (data) {
  return http.post('/shop/stock/soldout', data)
}

/** 恢复售卖。 */
export function restoreDish (data) {
  return http.post('/shop/stock/restore', data)
}

/** 沽清操作记录。 */
export function listSoldoutRecords (date) {
  return http.get('/shop/stock/soldout-records', { params: { date } })
}

/** 低库存预警清单。 */
export function lowStockList (threshold) {
  return http.get('/shop/stock/low-stock', { params: { threshold } })
}

// ====================================================================
// 骑手与配送（W12）
// ====================================================================

/** 骑手列表。params: { status } */
export function listRiders (params) {
  return http.get('/shop/rider/list', { params })
}

export function createRider (data) {
  return http.post('/shop/rider', data)
}

export function updateRider (id, data) {
  return http.put(`/shop/rider/${id}`, data)
}

export function deleteRider (id) {
  return http.delete(`/shop/rider/${id}`)
}

/** 可接单的骑手（空闲且在手单数未满）。 */
export function availableRiders () {
  return http.get('/shop/rider/available')
}

/** 上下线。 */
export function setRiderStatus (id, status) {
  // 参数名必须是 value：后端 ShopRiderController.setStatus 用的是
  // @RequestParam("value")。之前这里写成 status，调用会 400 参数缺失，
  // 表现为「点上下线没反应」——前后端参数名不一致是这类静默失败的高发区。
  return http.post(`/shop/rider/${id}/status`, null, { params: { value: status } })
}

/** 骑手排行（按今日完成单数）。 */
export function riderRank () {
  return http.get('/shop/rider/rank')
}

/** 配送总览。 */
export function deliveryOverview () {
  return http.get('/shop/delivery/overview')
}

/** 待派单列表。 */
export function pendingDeliveries () {
  return http.get('/shop/delivery/pending')
}

/**
 * 进行中的配送任务。
 *
 * 后端没有 /delivery/list 这个接口 —— 配送页需要的是
 * 「待派 + 在途」两批，分别由 /pending 与 /overview 提供；
 * 这里把两处合起来给页面用，避免页面自己拼两个请求。
 */
export function listDeliveries (params) {
  return http.get('/shop/delivery/pending', { params })
}

/** 自动派单（挑在手单数最少的空闲骑手）。 */
export function autoAssignDelivery (orderId) {
  // orderId 在路径里，不是 query：后端签名是 @PostMapping("/{orderId}/auto-assign")
  return http.post(`/shop/delivery/${orderId}/auto-assign`)
}

/** 手动派单。 */
export function manualAssignDelivery (data) {
  return http.post('/shop/delivery/assign', data)
}

/** 骑手取货。 */
export function pickupDelivery (orderId) {
  return http.post(`/shop/delivery/${orderId}/pickup`)
}

/** 骑手送达。 */
export function arriveDelivery (orderId) {
  return http.post(`/shop/delivery/${orderId}/arrive`)
}

/** 取消配送任务。 */
export function cancelDelivery (orderId) {
  return http.post(`/shop/delivery/${orderId}/cancel`)
}

/** 某订单的配送轨迹。 */
export function deliveryTrack (orderId) {
  return http.get(`/shop/delivery/${orderId}/track`)
}

// ====================================================================
// 财务与对账（W12）
// ====================================================================

/** 财务看板：今日/本周/本月 + 环比。 */
export function financeDashboard () {
  return http.get('/shop/finance/dashboard')
}

/** 营收报表。 */
export function revenueReport (from, to) {
  return http.get('/shop/finance/revenue', { params: { from, to } })
}

/** 趋势。granularity: day | week | month */
export function revenueTrend (from, to, granularity) {
  return http.get('/shop/finance/trend', { params: { from, to, granularity } })
}

/** 24 小时下单分布。 */
export function hourlyDistribution (date) {
  return http.get('/shop/finance/hourly', { params: { date } })
}

/** 分类销售。 */
export function categorySales (from, to) {
  return http.get('/shop/finance/category', { params: { from, to } })
}

/** 菜品销售排行。 */
export function dishRanking (from, to, limit) {
  return http.get('/shop/finance/dish-ranking', { params: { from, to, limit } })
}

/** 支付方式分布。 */
export function paymentMethods (from, to) {
  return http.get('/shop/finance/payment-methods', { params: { from, to } })
}

/** 退款原因分析。 */
export function refundReasons (from, to) {
  return http.get('/shop/finance/refund-reasons', { params: { from, to } })
}

/** 星期几经营规律。 */
export function weekdayPattern (from, to) {
  return http.get('/shop/finance/weekday', { params: { from, to } })
}

/** 复购分析。 */
export function retentionReport (from, to) {
  return http.get('/shop/finance/retention', { params: { from, to } })
}

/** 申请退款（整单全退）。 */
export function applyRefund (data) {
  return http.post('/shop/finance/refund', data)
}

/** 退款记录。 */
export function listRefunds (from, to) {
  return http.get('/shop/finance/refunds', { params: { from, to } })
}

/**
 * 导出 CSV。
 *
 * 用 blob 下载而不是 window.open，因为要带 Authorization 头——
 * window.open 不会带 token，后端会 401。
 */
export function exportFinanceCsv (from, to) {
  return http.get('/shop/finance/export', {
    params: { from, to },
    responseType: 'blob'
  })
}

// ====================================================================
// 预约单（W12）
// ====================================================================

/** 商家的预约单列表。params: { status, date } */
export function listReservations (params) {
  return http.get('/shop/reservation/list', { params })
}

/** 确认预约（1→2）。 */
export function confirmReservation (id) {
  return http.post(`/shop/reservation/${id}/confirm`)
}

/** 完成预约（2→3）。 */
export function completeReservation (id) {
  return http.post(`/shop/reservation/${id}/complete`)
}

// ====================================================================
// 会员（W12）
// ====================================================================

/** 会员列表（按等级/积分排序）。 */
export function listMembers (params) {
  return http.get('/shop/member/list', { params })
}

/** 某个会员的详情（含积分与等级）。后端是 /member/{userId}，不是 /points 子路径。 */
export function memberPointsDetail (userId) {
  return http.get(`/shop/member/${userId}`)
}

/** 等级规则。 */
export function memberLevelRules () {
  return http.get('/shop/member/levels')
}
