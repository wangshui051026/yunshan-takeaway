import http from './request'

// ---------- 套餐 ----------
export function listSetmeals (params) {
  return http.get('/shop/setmeal/list', { params })
}

export function setmealDetail (id) {
  return http.get(`/shop/setmeal/${id}`)
}

export function createSetmeal (data) {
  return http.post('/shop/setmeal', data)
}

export function updateSetmeal (id, data) {
  return http.put(`/shop/setmeal/${id}`, data)
}

export function setSetmealStatus (id, value) {
  return http.post(`/shop/setmeal/${id}/status`, null, { params: { value } })
}

export function deleteSetmeal (id) {
  return http.delete(`/shop/setmeal/${id}`)
}
