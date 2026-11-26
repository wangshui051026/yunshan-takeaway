export const TOKEN_KEY = 'yunshan_user_token'
export const NAME_KEY = 'yunshan_user_name'
const BASE_URL = 'http://localhost:8080/api'

function toLogin () {
  wx.removeStorageSync(TOKEN_KEY)
  wx.removeStorageSync(NAME_KEY)
  const pages = getCurrentPages()
  const current = pages.length ? pages[pages.length - 1].route : ''
  if (current !== 'pages/login/login') {
    wx.reLaunch({ url: '/pages/login/login' })
  }
}

/**
 * 统一请求：后端返回 {code,msg,data,timestamp}
 * - code=200 直接把 data 交给页面
 * - 401 清 token 回登录页
 * - 其余把后端 msg 原样弹出来，不吞掉业务原因
 */
export function request (path, options = {}) {
  const { method = 'GET', data, auth = true, silent = false } = options

  return new Promise((resolve, reject) => {
    const header = { 'Content-Type': 'application/json' }
    if (auth) {
      const token = wx.getStorageSync(TOKEN_KEY)
      if (token) {
        header.Authorization = 'Bearer ' + token
      }
    }

    wx.request({
      url: BASE_URL + path,
      method,
      data,
      header,
      timeout: 10000,
      success (res) {
        const body = res.data || {}
        if (res.statusCode === 401 || body.code === 401) {
          toLogin()
          if (!silent) {
            wx.showToast({ title: '登录已失效，请重新登录', icon: 'none' })
          }
          reject(new Error(body.msg || '未登录'))
          return
        }
        if (body.code === 200) {
          resolve(body.data)
          return
        }
        if (!silent) {
          wx.showToast({ title: body.msg || '请求失败', icon: 'none' })
        }
        reject(new Error(body.msg || '请求失败'))
      },
      fail (err) {
        if (!silent) {
          wx.showToast({ title: '连不上服务，检查后端 8080', icon: 'none' })
        }
        reject(err)
      }
    })
  })
}

export function hasToken () {
  return !!wx.getStorageSync(TOKEN_KEY)
}
