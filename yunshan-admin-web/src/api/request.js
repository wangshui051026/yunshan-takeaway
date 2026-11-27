import axios from 'axios'
import { toastError } from '../utils/toast'

export const TOKEN_KEY = 'yunshan_admin_token'
export const NAME_KEY = 'yunshan_admin_name'
export const ROLE_KEY = 'yunshan_admin_role'
export const ID_KEY = 'yunshan_admin_id'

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
  localStorage.removeItem(ROLE_KEY)
  localStorage.removeItem(ID_KEY)
  if (!window.location.hash.startsWith('#/login')) {
    window.location.hash = '#/login'
  }
}

http.interceptors.response.use(
  response => {
    const body = response.data
    if (body && body.code === 200) {
      return body.data
    }
    if (body && body.code === 401) {
      toLogin()
      toastError('登录已失效，请重新登录')
      return Promise.reject(new Error(body.msg || '未登录'))
    }
    // 业务拒绝：透出后端原话，不换成「操作失败」
    toastError((body && body.msg) || '请求失败')
    return Promise.reject(new Error((body && body.msg) || '请求失败'))
  },
  error => {
    const status = error.response && error.response.status
    const body = error.response && error.response.data
    if (status === 401) {
      // 登录接口本身的 401 是口令错误，交给页面内联提示，不跳转
      if (body && body.code === 401 && !window.location.hash.startsWith('#/login')) {
        toLogin()
      }
      toastError((body && body.msg) || '用户名或密码错误')
    } else if (status) {
      toastError('服务异常（' + status + '），请稍后重试')
    } else {
      toastError('连不上服务，请确认后端已在 8080 启动')
    }
    return Promise.reject(error)
  }
)

export default http
