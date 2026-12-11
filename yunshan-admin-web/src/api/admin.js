import http from './request'

export function login (username, password) {
  return http.post('/admin/auth/login', { username, password })
}

/** 总览聚合：今日 KPI、7 态分布、近 7 日趋势、热销 Top5 */
export function overview () {
  return http.get('/admin/overview')
}

// ---------- 账号权限（仅超级管理员） ----------
export function listAccounts () {
  return http.get('/admin/account/list')
}

export function createAccount (data) {
  return http.post('/admin/account', data)
}

export function updateAccount (id, data) {
  return http.put(`/admin/account/${id}`, data)
}

export function setAccountStatus (id, value) {
  return http.post(`/admin/account/${id}/status`, null, { params: { value } })
}

export function resetAccountPassword (id, password) {
  return http.post(`/admin/account/${id}/password`, { password })
}

export function deleteAccount (id) {
  return http.delete(`/admin/account/${id}`)
}

// ---------- 操作日志 ----------
export function listLogs (params) {
  return http.get('/admin/log/list', { params })
}

export function logModules () {
  return http.get('/admin/log/modules')
}

/** W6：来源选项（全部 / 后台 admin / 商家 shop）。 */
export function logSources () {
  return http.get('/admin/log/sources')
}

export function logSummary () {
  return http.get('/admin/log/summary')
}

// ---------- 订单监控（只读） ----------
export function listAllOrders (params) {
  return http.get('/admin/order/list', { params })
}

export function adminOrderDetail (id) {
  return http.get(`/admin/order/${id}`)
}

// ---------- 菜品审核（只读） ----------
export function listAllDishes (params) {
  return http.get('/admin/dish/list', { params })
}

export function allCategories () {
  return http.get('/admin/dish/categories')
}

// ---------- 套餐审核（只读，W5） ----------
export function listAllSetmeals (params) {
  return http.get('/admin/setmeal/list', { params })
}

export function allSetmealCategories () {
  return http.get('/admin/setmeal/categories')
}

// ---------- 会员与积分（W14） ----------
//
// 说明：后台端整体是只读的（见 AGENTS.md 第一节），
// 会员这里有两个写接口是**刻意的例外**：
//   - points/adjust：运营补偿/活动赠送，落流水可追溯
//   - levels/recalc：重算等级，只是把缓存列刷新到正确值，不改业务规则
// 它们都改不了订单、菜品、账号这些「监管对象」，所以不破坏只读边界。

/** 会员统计：总人数、本月活跃、积分总量、等级分布 */
export function getMemberStats () {
  return http.get('/admin/member/stats')
}

/** 手工调整积分。delta 正数加分、负数扣分；reason 会进流水 */
export function adjustPoints (userId, delta, reason) {
  return http.post('/admin/member/points/adjust', { userId, delta, reason })
}

/** 五档等级规则（门槛、倍率、折扣） */
export function getMemberLevels () {
  return http.get('/admin/member/levels')
}

/** 触发全量等级重算，返回处理人数 */
export function recalcMemberLevels () {
  return http.post('/admin/member/levels/recalc')
}
