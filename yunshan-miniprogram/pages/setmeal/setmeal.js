import { getSetmealDetail, addSetmealCart } from '../../utils/api'
import { hasToken } from '../../utils/request'
import { money } from '../../utils/format'
import { IMAGE_BASE } from '../../utils/config'

Page({
  data: {
    id: null,
    loading: true,
    error: false,
    setmeal: {},
    number: 1,
    totalText: '0.00',
    adding: false
  },

  onLoad (options) {
    if (!hasToken()) {
      wx.reLaunch({ url: '/pages/login/login' })
      return
    }
    const id = Number(options && options.id)
    if (!id) {
      this.setData({ loading: false, error: true })
      return
    }
    this.setData({ id })
    this.load(id)
  },

  load (id) {
    this.setData({ loading: true, error: false })
    getSetmealDetail(id)
      .then(data => {
        const price = Number(data.price || 0)
        const original = Number(data.originalPrice || 0)
        const discount = Number(data.discount || 0)
        const setmeal = {
          id: data.id,
          name: data.name,
          description: data.description,
          imageUrl: data.image ? IMAGE_BASE + data.image : '',
          price,
          priceText: money(price),
          originalText: money(original),
          discountText: money(discount),
          hasDiscount: discount > 0,
          dishKinds: data.dishKinds || (data.dishes || []).length,
          items: (data.dishes || []).map(item => ({
            dishId: item.dishId,
            name: item.name,
            copies: item.copies,
            priceText: money(item.price || 0),
            imageUrl: item.image ? IMAGE_BASE + item.image : ''
          }))
        }
        setmeal.totalCopies = setmeal.items.reduce((acc, item) => acc + Number(item.copies || 0), 0)
        this.setData({
          setmeal,
          loading: false,
          totalText: money(price * this.data.number)
        })
      })
      .catch(() => {
        this.setData({ loading: false, error: true })
      })
  },

  minus () {
    if (this.data.number <= 1) return
    this.setNumber(this.data.number - 1)
  },

  plus () {
    if (this.data.number >= 99) return
    this.setNumber(this.data.number + 1)
  },

  /**
   * 份数变化时重算合计。
   * 金额在前端只是「显示」：真正入库的由后端按 setmeal.price 重算，
   * 所以这里用浮点也安全，但仍旧只显示两位。
   */
  setNumber (number) {
    this.setData({
      number,
      totalText: money(Number(this.data.setmeal.price || 0) * number)
    })
  },

  onAdd () {
    if (this.data.adding) return
    this.setData({ adding: true })
    addSetmealCart(this.data.id, this.data.number)
      .then(() => {
        this.setData({ adding: false })
        wx.showToast({ title: '已加入购物车', icon: 'success' })
      })
      .catch(() => {
        // 失败必须复原按钮，否则会一直停在「加入中」
        this.setData({ adding: false })
      })
  },

  goBack () {
    wx.switchTab({ url: '/pages/menu/menu' })
  }
})
