import axios from 'axios'
import { toastError } from '../utils/toast'

export const TOKEN_KEY = 'yunshan_shop_token'
export const NAME_KEY = 'yunshan_shop_name'

const http = axios.create({
  baseURL: '/api',
  timeout: 10000
})

http.interceptors.request.use(config => {
  const token = localStorage.getItem(TOKEN_KEY)
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

function toLogin () {
  localStorage.removeItem(TOKEN_KEY)
  localStorage.removeItem(NAME_KEY)
  if (!window.location.hash.startsWith('#/login')) {
    window.location.hash = '#/login'
  }
}

http.interceptors.response.use(
  response => {
    const body = response.data
    // 后端统一 {code, msg, data, timestamp}，成功直接把 data 交给页面
    if (body && body.code === 200) {
      return body.data
    }
    if (body && body.code === 401) {
      toLogin()
      toastError('登录已失效，请重新登录')
      return Promise.reject(new Error(body.msg || '未登录'))
    }
    // 业务拒绝：把后端原话透出来，别换成「操作失败」
    toastError((body && body.msg) || '请求失败')
    return Promise.reject(new Error((body && body.msg) || '请求失败'))
  },
  error => {
    const status = error.response && error.response.status
    if (status === 401) {
      toLogin()
      toastError('登录已失效，请重新登录')
    } else if (status) {
      toastError('服务异常（' + status + '），请稍后重试')
    } else {
      toastError('连不上服务，请确认后端已在 8080 启动')
    }
    return Promise.reject(error)
  }
)

export default http
