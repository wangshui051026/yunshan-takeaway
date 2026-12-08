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
    // 评价入口由后端算（reviewable / reviewed），前端不自己拼「已完成 && 未评价」
    reviewable: false,
    reviewed: false,
    paying: false,
    cancelling: false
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
          canPay: Number(order.status) === 1,
          reviewable: !!data.reviewable,
          reviewed: !!data.reviewed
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

  onCancel () {
    if (this.data.cancelling) return
    wx.showModal({
      title: '取消订单',
      content: '取消后这单不会再保留，需要重新下单',
      confirmText: '确认取消',
      confirmColor: '#c8452b',
      success: res => {
        if (!res.confirm) return
        this.setData({ cancelling: true })
        cancelOrder(this.data.id)
          .then(() => {
            this.setData({ cancelling: false })
            wx.showToast({ title: '已取消', icon: 'none' })
            this.load()
          })
          .catch(() => {
            // 失败时按钮必须复原，否则会一直停在「取消中」
            this.setData({ cancelling: false })
          })
      }
    })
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

  goReview () {
    wx.navigateTo({ url: '/pages/review/review?id=' + this.data.id })
  },

  onPullDownRefresh () {
    this.load().then(() => wx.stopPullDownRefresh())
  }
})
