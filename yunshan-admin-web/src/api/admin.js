import http from './request'

export function login (username, password) {
  return http.post('/admin/auth/login', { username, password })
}

/** 总览聚合：今日 KPI、7 态分布、近 7 日趋势、热销 Top5 */
export function overview () {
  return http.get('/admin/overview')
}
