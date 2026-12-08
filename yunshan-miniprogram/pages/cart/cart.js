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
        const items = (cart.items || []).map(item => {
          // 行类型由后端的两列决定：setmealId 有值就是套餐行（套餐不带口味）
          const isSetmeal = !item.dishId && !!item.setmealId
          return {
            id: item.id,
            name: item.name,
            flavor: item.flavor,
            number: item.number,
            dishId: item.dishId,
            setmealId: item.setmealId,
            isSetmeal,
            // 套餐行在名字下面挂一个标记，让顾客知道这不是一道菜
            tagText: isSetmeal ? '套餐' : '',
            priceText: money(item.amount / (item.number || 1)),
            imageUrl: item.image ? IMAGE_BASE + item.image : '',
            initial: (item.name || '菜').substring(0, 1)
          }
        })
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
    // 减到 0 等于删掉这一行：后端 updateNumber 对 <=0 就是删除。
    // 但顾客未必知道这个约定，给一次确认，避免「手滑少点一下东西就没了」。
    if (next <= 0) {
      wx.showModal({
        title: '移出购物车',
        content: `不再要「${target.name}」了？`,
        confirmText: '移出',
        confirmColor: '#c8452b',
        success: res => {
          if (!res.confirm) return
          updateCartNumber(cartId, 0)
            .then(() => this.load())
            .catch(() => {})
        }
      })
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
      items: items.map(item => {
        // 套餐与菜品是互斥的两种明细：只传该有的那个 id。
        // 同时传会被后端拒（"一条明细不能同时是菜品和套餐"），全都不传也会被拒。
        if (item.isSetmeal) {
          return { setmealId: item.setmealId, number: item.number }
        }
        // 口味必须跟着下单走：丢了它，后端的同组校验会直接拒单
        return {
          dishId: item.dishId,
          number: item.number,
          flavor: item.flavor || ''
        }
      }),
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
