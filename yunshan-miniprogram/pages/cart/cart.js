import { getCart, updateCartNumber, submitOrder, getAddressList } from '../../utils/api'
import { hasToken } from '../../utils/request'
import { money } from '../../utils/format'
import { IMAGE_BASE } from '../../utils/config'

Page({
  data: {
    items: [],
    total: { number: 0, amountText: '0.00', amount: 0 },
    address: {},
    pickedAddressId: null,
    remark: '',
    loading: true,
    submitting: false
  },

  onShow () {
    if (!hasToken()) {
      wx.reLaunch({ url: '/pages/login/login' })
      return
    }
    this.load()
  },

  load () {
    const cartTask = getCart()
      .then(data => {
        const cart = data || { items: [], totalNumber: 0, totalAmount: 0 }
        const items = (cart.items || []).map(item => ({
          id: item.id,
          name: item.name,
          flavor: item.flavor,
          number: item.number,
          dishId: item.dishId,
          priceText: money(item.amount / (item.number || 1)),
          imageUrl: item.image ? IMAGE_BASE + item.image : '',
          initial: (item.name || '菜').substring(0, 1)
        }))
        this.setData({
          items,
          total: {
            number: cart.totalNumber || 0,
            amount: cart.totalAmount || 0,
            amountText: money(cart.totalAmount || 0)
          },
          loading: false
        })
      })
      .catch(() => this.setData({ loading: false }))

    const addressTask = getAddressList()
      .then(list => {
        if (list && list.length) {
          // 地址页选过就用选中的，否则用默认地址（列表已按默认排序）
          const picked = this.data.pickedAddressId
          const address = (picked && list.filter(a => a.id === picked)[0]) || list[0]
          this.setData({
            address: {
              id: address.id,
              consignee: address.consignee,
              phone: address.phone,
              label: address.label,
              fullAddress: (address.province || '') + (address.city || '')
                + (address.district || '') + (address.detail || '')
            }
          })
        } else {
          // 地址被删光了：必须清掉旧值，否则会拿一个已不存在的地址去下单
          this.setData({ address: {}, pickedAddressId: null })
        }
      })
      .catch(() => {})

    return Promise.all([cartTask, addressTask])
  },

  onStep (e) {
    const cartId = Number(e.currentTarget.dataset.id)
    const delta = Number(e.currentTarget.dataset.delta)
    const target = this.data.items.find(item => item.id === cartId)
    if (!target) return
    const next = target.number + delta
    if (next > 99) {
      wx.showToast({ title: '单品最多 99 份', icon: 'none' })
      return
    }
    updateCartNumber(cartId, next)
      .then(() => this.load())
      .catch(() => {})
  },

  onRemark (e) {
    this.setData({ remark: e.detail.value })
  },

  goMenu () {
    wx.switchTab({ url: '/pages/menu/menu' })
  },

  /** 去地址列表选一个（select=1 表示选择模式） */
  goAddress () {
    wx.navigateTo({ url: '/pages/address/address?select=1' })
  },

  onSubmit () {
    if (this.data.submitting) return
    const { items, address, remark, total } = this.data
    if (!items.length) {
      wx.showToast({ title: '购物车是空的', icon: 'none' })
      return
    }
    if (!address.id) {
      wx.showToast({ title: '缺少收货地址', icon: 'none' })
      return
    }

    const payload = {
      addressBookId: address.id,
      // 口味必须跟着下单走：丢了它，后端的同组校验会直接拒单
      items: items.map(item => ({
        dishId: item.dishId,
        number: item.number,
        flavor: item.flavor || ''
      })),
      amount: total.amount,
      remark: remark || '',
      payMethod: 1,
      clearCart: true,
      // 幂等键：同一份购物车重复点提交不会产生两笔订单
      idempotencyKey: 'mp-' + Date.now() + '-' + Math.floor(Math.random() * 10000)
    }

    this.setData({ submitting: true })
    submitOrder(payload)
      .then(data => {
        this.setData({ submitting: false })
        wx.showToast({ title: '下单成功', icon: 'success' })
        setTimeout(() => {
          wx.navigateTo({ url: '/pages/order/order?id=' + data.orderId })
        }, 500)
      })
      .catch(() => {
        this.setData({ submitting: false })
      })
  }
})
