import { getMenu, getShopLocation, addCart, addSetmealCart, getCart } from '../../utils/api'
import { hasToken } from '../../utils/request'
import { money } from '../../utils/format'
import { IMAGE_BASE } from '../../utils/config'

Page({
  data: {
    shop: {},
    categories: [],
    activeIndex: 0,
    current: { dishes: [], setmeals: [] },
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
        const categories = (list || []).map(category => {
          // 菜品与套餐在同一个分类里互斥：type=1 是菜、type=2 是套餐。
          // 两个数组都转成同样的形状，wxml 只按 item.kind 决定画哪个徽标。
          const items = []

          ;(category.dishes || []).forEach(dish => {
            const rating = Number(dish.rating || 0)
            const filled = Math.round(rating)
            items.push({
              kind: 'dish',
              id: dish.id,
              name: dish.name,
              description: dish.description,
              priceText: money(dish.price),
              imageUrl: dish.image ? IMAGE_BASE + dish.image : '',
              rating: rating ? rating.toFixed(1) : '',
              hasFlavor: !!dish.hasFlavor,
              reviewCount: dish.reviewCount || 0,
              stars: '★'.repeat(filled) + '☆'.repeat(5 - filled)
            })
          })

          ;(category.setmeals || []).forEach(setmeal => {
            items.push({
              kind: 'setmeal',
              id: setmeal.id,
              name: setmeal.name,
              description: setmeal.description,
              priceText: money(setmeal.price),
              originalText: money(setmeal.originalPrice),
              discountText: setmeal.discount > 0 ? money(setmeal.discount) : '',
              dishKinds: setmeal.dishKinds || 0,
              imageUrl: setmeal.image ? IMAGE_BASE + setmeal.image : ''
            })
          })

          return {
            id: category.id,
            name: category.name,
            type: category.type,
            items
          }
        }).filter(category => category.items.length)

        const activeIndex = categories.length
          ? Math.min(this.data.activeIndex, categories.length - 1)
          : 0
        this.setData({
          categories,
          activeIndex,
          current: categories[activeIndex] || { dishes: [], setmeals: [], items: [] },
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
      current: this.data.categories[index] || { dishes: [], setmeals: [], items: [] }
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
        this.buzz()
        this.refreshCart()
      })
      .catch(() => {})
  },

  /** 套餐直接加购（没有规格要选，多一层跳转只是多一次点击） */
  onAddSetmeal (e) {
    const setmealId = Number(e.currentTarget.dataset.id)
    addSetmealCart(setmealId, 1)
      .then(() => {
        this.buzz()
        this.refreshCart()
      })
      .catch(() => {})
  },

  buzz () {
    if (wx.vibrateShort) {
      try {
        wx.vibrateShort({ type: 'light' })
      } catch (err) {
        // 部分机型不支持，忽略
      }
    }
  },

  openDish (e) {
    const id = e.currentTarget.dataset.id
    wx.navigateTo({ url: '/pages/dish/dish?id=' + id })
  },

  openSetmeal (e) {
    const id = e.currentTarget.dataset.id
    wx.navigateTo({ url: '/pages/setmeal/setmeal?id=' + id })
  },

  goCart () {
    if (this.data.cart.totalNumber === 0) {
      wx.showToast({ title: '还没选菜', icon: 'none' })
      return
    }
    wx.switchTab({ url: '/pages/cart/cart' })
  }
})
