App({
  globalData: {
    // 小程序不走 devServer 代理，直连后端；开发者工具里要勾「不校验合法域名」
    baseUrl: 'http://localhost:8080/api',
    userInfo: null
  },

  onLaunch () {
    const token = wx.getStorageSync('yunshan_user_token')
    if (token) {
      this.globalData.hasToken = true
    }
  }
})
