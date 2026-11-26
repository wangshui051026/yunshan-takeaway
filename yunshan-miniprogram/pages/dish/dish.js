import { request } from '../../utils/request'
import { addCart } from '../../utils/api'
import { money, timeText } from '../../utils/format'
import { IMAGE_BASE } from '../../utils/config'

const MAX_NUMBER = 99

Page({
  data: {
    id: null,
    dish: {},
    summary: {},
    stars: '',
    bars: [],
    reviews: [],
    number: 1,
    totalText: '0.00',
    submitting: false,
    loading: true,
    error: false
  },

  onLoad (options) {
    this.setData({ id: options.id })
    this.load()
  },

  load () {
    const id = this.data.id
    this.setData({ loading: true, error: false })

    const dishTask = request('/user/dish/' + id).then(dish => {
      const rating = Number(dish.rating || 0)
      const filled = Math.round(rating)
      const price = Number(dish.price || 0)
      this.setData({
        dish: {
          id: dish.id,
          name: dish.name,
          description: dish.description,
          price,
          priceText: money(price),
          imageUrl: dish.image ? IMAGE_BASE + dish.image : ''
        },
        stars: '★'.repeat(filled) + '☆'.repeat(5 - filled),
        totalText: money(price * this.data.number)
      })
    })

    const reviewTask = request('/user/dish/' + id + '/reviews').then(data => {
      if (!data) return
      const summary = data.summary || {}
      const list = data.list || []
      const distribution = summary.distribution || [0, 0, 0, 0, 0, 0]
      const total = summary.reviewCount || 0

      const bars = [5, 4, 3, 2, 1].map(star => ({
        star,
        count: distribution[star] || 0,
        percent: total ? Math.round((distribution[star] || 0) / total * 100) : 0
      }))

      // 推荐率 = 4 星及以上占比，比"平均分"更直观
      const good = (distribution[4] || 0) + (distribution[5] || 0)

      this.setData({
        summary: {
          rating: summary.rating ? Number(summary.rating).toFixed(1) : '—',
          reviewCount: total,
          recommended: total ? Math.round(good / total * 100) : 0
        },
        bars,
        reviews: list.map(item => ({
          id: item.id,
          nickname: item.nickname,
          content: item.content,
          rating: item.rating,
          stars: '★'.repeat(item.rating) + '☆'.repeat(5 - item.rating),
          initial: (item.nickname || '食').substring(0, 1),
          timeText: timeText(item.createTime)
        }))
      })
    })

    Promise.all([
      dishTask.catch(() => this.setData({ error: true })),
      reviewTask.catch(() => {})
    ]).then(() => this.setData({ loading: false }))
  },

  dec () {
    if (this.data.number <= 1) return
    this.setNumber(this.data.number - 1)
  },

  inc () {
    if (this.data.number >= MAX_NUMBER) return
    this.setNumber(this.data.number + 1)
  },

  setNumber (number) {
    this.setData({
      number,
      totalText: money((this.data.dish.price || 0) * number)
    })
  },

  onAdd () {
    if (this.data.submitting) return
    this.setData({ submitting: true })
    addCart(Number(this.data.id), this.data.number)
      .then(() => {
        wx.showToast({ title: '已加入购物车', icon: 'success' })
        setTimeout(() => wx.navigateBack(), 600)
      })
      .catch(() => {
        // 失败时恢复按钮，否则用户会以为卡住了
        this.setData({ submitting: false })
      })
  },

  goBack () {
    wx.navigateBack({
      fail () {
        wx.switchTab({ url: '/pages/menu/menu' })
      }
    })
  }
})
