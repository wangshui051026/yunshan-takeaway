import { request } from '../../utils/request'
import { addCart } from '../../utils/api'
import { money, timeText } from '../../utils/format'
import { IMAGE_BASE } from '../../utils/config'

Page({
  data: {
    id: null,
    dish: {},
    summary: {},
    stars: '',
    bars: [],
    reviews: [],
    loading: true
  },

  onLoad (options) {
    this.setData({ id: options.id })
    this.load()
  },

  load () {
    const id = this.data.id
    const dishTask = request('/user/dish/' + id).then(dish => {
      const rating = Number(dish.rating || 0)
      const filled = Math.round(rating)
      this.setData({
        dish: {
          id: dish.id,
          name: dish.name,
          description: dish.description,
          priceText: money(dish.price),
          imageUrl: dish.image ? IMAGE_BASE + dish.image : ''
        },
        stars: '★'.repeat(filled) + '☆'.repeat(5 - filled),
        loading: false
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

      this.setData({
        summary: {
          rating: summary.rating ? Number(summary.rating).toFixed(1) : '—',
          reviewCount: total
        },
        bars,
        reviews: list.map(item => ({
          id: item.id,
          nickname: item.nickname,
          content: item.content,
          stars: '★'.repeat(item.rating) + '☆'.repeat(5 - item.rating),
          initial: (item.nickname || '食').substring(0, 1),
          timeText: timeText(item.createTime)
        }))
      })
    })

    Promise.all([dishTask.catch(() => {}), reviewTask.catch(() => {})])
      .then(() => this.setData({ loading: false }))
  },

  onAdd () {
    addCart(Number(this.data.id), 1)
      .then(() => {
        wx.showToast({ title: '已加入购物车', icon: 'success' })
        setTimeout(() => wx.navigateBack(), 600)
      })
      .catch(() => {})
  }
})
