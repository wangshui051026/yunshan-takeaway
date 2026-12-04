import { getOrderDetail, submitReview } from '../../utils/api'
import { hasToken } from '../../utils/request'
import { IMAGE_BASE } from '../../utils/config'

const STAR_LABELS = ['', '很差', '一般', '还行', '满意', '超赞']

Page({
  data: {
    orderId: null,
    loading: true,
    error: false,
    items: [],
    submitting: false,
    starLabels: STAR_LABELS
  },

  onLoad (options) {
    if (!hasToken()) {
      wx.reLaunch({ url: '/pages/login/login' })
      return
    }
    const orderId = Number(options && options.id)
    if (!orderId) {
      this.setData({ loading: false, error: true })
      return
    }
    this.setData({ orderId })
    this.load(orderId)
  },

  load (orderId) {
    this.setData({ loading: true, error: false })
    getOrderDetail(orderId)
      .then(data => {
        const details = (data && data.details) || []
        // 套餐行（没有 dishId）不参与评价 —— 与后端同一口径，
        // 前端不列出来，顾客就不会遇到"点了没反应"
        const items = details
          .filter(detail => detail.dishId)
          .map((detail, index) => ({
            dishId: detail.dishId,
            name: detail.name,
            flavor: detail.flavor || '',
            imageUrl: detail.image ? IMAGE_BASE + detail.image : '',
            rating: 5,
            content: '',
            key: 'item-' + index
          }))

        if (!items.length) {
          this.setData({ loading: false, error: true })
          return
        }
        this.setData({ items, loading: false })
      })
      .catch(() => this.setData({ loading: false, error: true }))
  },

  onRate (e) {
    const index = Number(e.currentTarget.dataset.index)
    const rating = Number(e.currentTarget.dataset.rating)
    this.setData({ ['items[' + index + '].rating']: rating })
  },

  onContent (e) {
    const index = Number(e.currentTarget.dataset.index)
    this.setData({ ['items[' + index + '].content']: e.detail.value })
  },

  onSubmit () {
    if (this.data.submitting) return
    const items = this.data.items.filter(item => item.dishId)
    if (!items.length) return

    this.setData({ submitting: true })
    submitReview(this.data.orderId, items.map(item => ({
      dishId: item.dishId,
      rating: item.rating,
      content: item.content || ''
    })))
      .then(() => {
        this.setData({ submitting: false })
        wx.showToast({ title: '评价已提交', icon: 'success' })
        setTimeout(() => wx.navigateBack(), 700)
      })
      .catch(() => {
        // 失败必须复原按钮，否则会一直停在「提交中」
        this.setData({ submitting: false })
      })
  },

  goBack () {
    wx.navigateBack()
  }
})
