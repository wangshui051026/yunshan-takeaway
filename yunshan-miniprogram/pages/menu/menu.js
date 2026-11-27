import { getMenu, getShopLocation, addCart, getCart } from '../../utils/api'
import { hasToken } from '../../utils/request'
import { money } from '../../utils/format'
import { IMAGE_BASE } from '../../utils/config'

Page({
  data: {
    shop: {},
    categories: [],
    activeIndex: 0,
    current: { dishes: [] },
    cart: { totalNumber: 0, totalAmountText: '0.00' },
    loading: true
  },

  onShow () {
    if (!hasToken()) {
      wx.reLaunch({ url: '/pages/login/login' })
      return
    }
    this.loadAll()
  },

  onPullDownRefresh () {
    this.loadAll().then(() => wx.stopPullDownRefresh())
  },

  loadAll () {
    const menuTask = getMenu()
      .then(list => {
        const categories = (list || []).map(category => ({
          id: category.id,
          name: category.name,
          dishes: (category.dishes || []).map(dish => {
            const rating = Number(dish.rating || 0)
            const filled = Math.round(rating)
            return {
              id: dish.id,
              name: dish.name,
              description: dish.description,
              priceText: money(dish.price),
              imageUrl: dish.image ? IMAGE_BASE + dish.image : '',
              rating: rating ? rating.toFixed(1) : '',
              hasFlavor: !!dish.hasFlavor,
              reviewCount: dish.reviewCount || 0,
              stars: '★'.repeat(filled) + '☆'.repeat(5 - filled)
            }
          })
        }))
        const activeIndex = categories.length ? Math.min(this.data.activeIndex, categories.length - 1) : 0
        this.setData({
          categories,
          activeIndex,
          current: categories[activeIndex] || { dishes: [] },
          loading: false
        })
      })
      .catch(() => {
        this.setData({ loading: false })
      })

    const shopTask = getShopLocation()
      .then(shop => this.setData({ shop: shop || {} }))
      .catch(() => {})

    const cartTask = this.refreshCart()

    return Promise.all([menuTask, shopTask, cartTask])
  },

  refreshCart () {
    return getCart()
      .then(data => {
        const cart = data || { totalNumber: 0, totalAmount: 0 }
        this.setData({
          cart: {
            totalNumber: cart.totalNumber || 0,
            totalAmountText: money(cart.totalAmount || 0)
          }
        })
      })
      .catch(() => {})
  },

  onCategory (e) {
    const index = Number(e.currentTarget.dataset.index)
    this.setData({
      activeIndex: index,
      current: this.data.categories[index] || { dishes: [] }
    })
  },

  /** 需要选规格的菜：不在这里加购，直接进详情挑口味 */
  onSpec (e) {
    const dishId = Number(e.currentTarget.dataset.id)
    wx.navigateTo({ url: '/pages/dish/dish?id=' + dishId })
  },

  onAdd (e) {
    const dishId = Number(e.currentTarget.dataset.id)
    addCart(dishId, 1)
      .then(() => {
        if (wx.vibrateShort) {
          try {
            wx.vibrateShort({ type: 'light' })
          } catch (err) {
            // 部分机型不支持，忽略
          }
        }
        this.refreshCart()
      })
      .catch(() => {})
  },

  openDish (e) {
    const id = e.currentTarget.dataset.id
    wx.navigateTo({ url: '/pages/dish/dish?id=' + id })
  },

  goCart () {
    if (this.data.cart.totalNumber === 0) {
      wx.showToast({ title: '还没选菜', icon: 'none' })
      return
    }
    wx.switchTab({ url: '/pages/cart/cart' })
  }
})
