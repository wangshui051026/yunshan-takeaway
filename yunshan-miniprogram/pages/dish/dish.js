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
    flavorGroups: [],
    selected: {},
    flavorText: '',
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
      const flavorGroups = (dish.flavors || []).map(group => ({
        name: group.name,
        values: group.values || [],
        required: !!group.required
      }))

      this.setData({
        dish: {
          id: dish.id,
          name: dish.name,
          description: dish.description,
          price,
          priceText: money(price),
          imageUrl: dish.image ? IMAGE_BASE + dish.image : ''
        },
        flavorGroups,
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

  /** 点口味 chip：同值再点取消（必选组不允许取消） */
  onFlavor (e) {
    const { group, value, required } = e.currentTarget.dataset
    const selected = Object.assign({}, this.data.selected)
    if (selected[group] === value) {
      if (required) {
        wx.showToast({ title: group + '必须选一项', icon: 'none' })
        return
      }
      delete selected[group]
    } else {
      selected[group] = value
    }
    this.setData({ selected, flavorText: this.buildFlavorText(selected) })
  },

  buildFlavorText (selected) {
    if (!selected) return ''
    // 按分组顺序拼接，保证「微辣、不要葱」的顺序稳定
    return this.data.flavorGroups
      .map(group => selected[group.name])
      .filter(Boolean)
      .join('、')
  },

  /** 必选组没选就拦在门口，并指出是哪一组 */
  firstMissingRequired (selected) {
    for (let i = 0; i < this.data.flavorGroups.length; i++) {
      const group = this.data.flavorGroups[i]
      if (group.required && !selected[group.name]) return group.name
    }
    return ''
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
    const missing = this.firstMissingRequired(this.data.selected)
    if (missing) {
      wx.showToast({ title: '请选择「' + missing + '」', icon: 'none' })
      return
    }
    this.setData({ submitting: true })
    addCart(Number(this.data.id), this.data.number, this.data.flavorText)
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
