import http from './request'

// ---------- 菜品 ----------
export function listDishes (params) {
  return http.get('/shop/dish/list', { params })
}

export function dishDetail (id) {
  return http.get(`/shop/dish/${id}`)
}

export function createDish (data) {
  return http.post('/shop/dish', data)
}

export function updateDish (id, data) {
  return http.put(`/shop/dish/${id}`, data)
}

export function setDishStatus (id, value) {
  return http.post(`/shop/dish/${id}/status`, null, { params: { value } })
}

export function deleteDish (id) {
  return http.delete(`/shop/dish/${id}`)
}

// ---------- 分类 ----------
// type：1 菜品分类 / 2 套餐分类。套餐页要 2，菜品页要 1，别混用。
export function listCategories (type = 1) {
  return http.get('/shop/category/list', { params: { type } })
}

export function createCategory (data, type = 1) {
  return http.post('/shop/category', data, { params: { type } })
}

export function updateCategory (id, data) {
  return http.put(`/shop/category/${id}`, data)
}

export function deleteCategory (id) {
  return http.delete(`/shop/category/${id}`)
}

// ---------- 图片 ----------
/** 走 multipart：不要手动设 Content-Type，浏览器要自己带 boundary。 */
export function uploadImage (file) {
  const form = new FormData()
  form.append('file', file)
  return http.post('/shop/upload', form, { timeout: 20000 })
}

// ---------- 统计 ----------
export function getStats (days) {
  return http.get('/shop/stats/overview', { params: { days } })
}
