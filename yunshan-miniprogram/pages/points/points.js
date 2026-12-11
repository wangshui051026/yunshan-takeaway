import { getPointsAccount, getPointsLogs, getRedeemOptions, redeemPoints } from '../../utils/api'
import { hasToken } from '../../utils/request'
import { money } from '../../utils/format'

const TYPE_TEXT = {
  1: '下单获得',
  2: '兑换消耗',
  3: '退款扣回',
  4: '管理员调整'
}

Page({
  data: {
    account: {},
    logs: [],
    logsLoading: true,
    options: []
  },

  onShow () {
    if (!hasToken()) {
      wx.reLaunch({ url: '/pages/login/login' })
      return
    }
    this.loadAccount()
    this.loadLogs()
    this.loadOptions()
  },

  loadAccount () {
    getPointsAccount()
      .then(acc => {
        if (!acc) return
        this.setData({ account: this.shapeAccount(acc) })
      })
      .catch(() => {})
  },

  /**
   * 把后端的等级数据转成页面能直接显示的形状。
   *
   * discountRate 是 0.95 这种，要让用户看懂必须转成「95 折」。
   * 转换放 js 而不是 wxml：wxml 里做算术既难读又容易在小程序里出精度问题。
   */
  shapeAccount (acc) {
    const rate = Number(acc.discountRate == null ? 1 : acc.discountRate)
    const percent = rate * 10
    return {
      balance: acc.balance || 0,
      totalEarned: acc.totalEarned || 0,
      level: acc.level || 1,
      levelName: acc.levelName || '青铜',
      levelIcon: acc.levelIcon || '🌱',
      nextLevelName: acc.nextLevelName || '',
      pointsToNext: acc.pointsToNext || 0,
      progressPercent: acc.progressPercent || 0,
      discountRate: rate,
      discountText: Number.isInteger(percent) ? String(percent) : percent.toFixed(1)
    }
  },

  loadLogs () {
    getPointsLogs(50)
      .then(list => {
        const logs = (list || []).map(l => ({
          id: l.id,
          changeAmount: l.changeAmount,
          balanceAfter: l.balanceAfter,
          typeText: TYPE_TEXT[l.type] || '其他',
          timeText: this.timeText(l.createTime),
          remark: l.remark
        }))
        this.setData({ logs, logsLoading: false })
      })
      .catch(() => {
        this.setData({ logsLoading: false })
      })
  },

  timeText (raw) {
    if (!raw) return ''
    const s = String(raw).replace('T', ' ')
    return s.length >= 16 ? s.slice(0, 16) : s
  },

  loadOptions () {
    getRedeemOptions()
      .then(list => {
        this.setData({ options: list || [] })
      })
      .catch(() => {})
  },

  onRedeem (e) {
    const id = Number(e.currentTarget.dataset.id)
    const opt = this.data.options.find(o => o.id === id)
    if (!opt) return
    wx.showModal({
      title: '确认兑换',
      content: '用 ' + opt.points + ' 积分兑换「' + opt.name + '」？',
      confirmColor: '#c8452b',
      success: res => {
        if (!res.confirm) return
        redeemPoints(id)
          .then(() => {
            wx.showToast({ title: '兑换成功', icon: 'success' })
            this.loadAccount()
            this.loadLogs()
          })
          .catch(() => {})
      }
    })
  }
})
