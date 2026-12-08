import { sendSmsCode, login } from '../../utils/api'
import { TOKEN_KEY, NAME_KEY } from '../../utils/request'

Page({
  data: {
    phone: '13800138000',
    code: '1234',
    loading: false,
    counting: false,
    seconds: 60
  },

  onPhone (e) {
    this.setData({ phone: e.detail.value })
  },

  onCode (e) {
    this.setData({ code: e.detail.value })
  },

  onGetCode () {
    if (this.data.counting) return
    const phone = this.data.phone
    if (!/^1\d{10}$/.test(phone)) {
      wx.showToast({ title: '请输入 11 位手机号', icon: 'none' })
      return
    }
    sendSmsCode(phone)
      .then(code => {
        wx.showToast({ title: '验证码 ' + code, icon: 'none' })
        this.setData({ counting: true, seconds: 60, code: String(code) })
        this.tick()
      })
      .catch(() => {})
  },

  tick () {
    if (this.timer) clearInterval(this.timer)
    this.timer = setInterval(() => {
      const next = this.data.seconds - 1
      if (next <= 0) {
        clearInterval(this.timer)
        this.timer = null
        this.setData({ counting: false, seconds: 60 })
        return
      }
      this.setData({ seconds: next })
    }, 1000)
  },

  onLogin () {
    if (this.data.loading) return
    const { phone, code } = this.data
    if (!/^1\d{10}$/.test(phone)) {
      wx.showToast({ title: '请输入 11 位手机号', icon: 'none' })
      return
    }
    if (!code) {
      wx.showToast({ title: '请输入验证码', icon: 'none' })
      return
    }

    this.setData({ loading: true })
    login(phone, code)
      .then(data => {
        wx.setStorageSync(TOKEN_KEY, data.token)
        wx.setStorageSync(NAME_KEY, data.name || '食客')
        this.setData({ loading: false })
        wx.showToast({ title: '欢迎回来', icon: 'none' })
        setTimeout(() => {
          wx.switchTab({ url: '/pages/menu/menu' })
        }, 400)
      })
      .catch(() => {
        this.setData({ loading: false })
      })
  },

  onUnload () {
    if (this.timer) clearInterval(this.timer)
  }
})
