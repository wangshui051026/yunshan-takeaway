import axios from 'axios'
import { Message } from 'element-ui'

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
      Message.error('登录已失效，请重新登录')
      return Promise.reject(new Error(body.msg || '未登录'))
    }
    Message.error((body && body.msg) || '请求失败')
    return Promise.reject(new Error((body && body.msg) || '请求失败'))
  },
  error => {
    const status = error.response && error.response.status
    if (status === 401) {
      toLogin()
      Message.error('登录已失效，请重新登录')
    } else {
      Message.error('网络异常，请检查后端是否已启动（8080）')
    }
    return Promise.reject(error)
  }
)

export default http
