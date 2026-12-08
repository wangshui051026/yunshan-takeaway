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
