import { getOrderDetail, payOrder } from '../../utils/api'
import { hasToken } from '../../utils/request'
import { money, statusText, timeText } from '../../utils/format'

Page({
  data: {
    id: null,
    order: {},
    details: [],
    steps: [],
    statusText: '',
    canPay: false,
    paying: false
  },

  onLoad (options) {
    if (!hasToken()) {
      wx.reLaunch({ url: '/pages/login/login' })
      return
    }
    this.setData({ id: options.id })
    this.load()
  },

  load () {
    return getOrderDetail(this.data.id)
      .then(data => {
        if (!data) return
        const order = data.order || {}
        const details = (data.details || []).map(item => ({
          id: item.id,
          name: item.name,
          flavor: item.flavor,
          number: item.number,
          amountText: money(item.amount)
        }))

        this.setData({
          order: {
            ...order,
            amountText: money(order.amount)
          },
          details,
          statusText: data.statusText || statusText(order.status),
          steps: this.buildSteps(order),
          canPay: Number(order.status) === 1
        })
      })
      .catch(() => {})
  },

  buildSteps (order) {
    const raw = [
      { label: '已下单', time: order.orderTime },
      { label: '已支付', time: order.checkoutTime },
      { label: '开始派送', time: order.deliveryTime },
      { label: '已完成', time: order.completeTime }
    ]

    const status = Number(order.status)
    if (status === 6) {
      raw.push({ label: '已取消', time: order.cancelTime, reason: order.cancelReason, danger: true })
    } else if (status === 7) {
      raw.push({ label: '已退款', time: order.cancelTime, reason: order.cancelReason, danger: true })
    }

    const lastDone = raw.reduce((acc, step, index) => (step.time ? index : acc), -1)
    return raw.map((step, index) => ({
      label: step.label,
      reason: step.reason,
      timeText: step.time ? timeText(step.time) : '—',
      state: step.time ? (step.danger ? 'is-danger' : 'is-done') : (index === lastDone + 1 ? 'is-current' : 'is-todo')
    }))
  },

  onPay () {
    if (this.data.paying) return
    this.setData({ paying: true })
    payOrder(this.data.id, 1)
      .then(res => {
        this.setData({ paying: false })
        wx.showToast({ title: res && res.reused ? '该单已支付' : '支付成功', icon: 'success' })
        this.load()
      })
      .catch(() => {
        this.setData({ paying: false })
      })
  },

  onPullDownRefresh () {
    this.load().then(() => wx.stopPullDownRefresh())
  }
})
