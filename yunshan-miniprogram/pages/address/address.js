import { getAddressList, deleteAddress, setDefaultAddress } from '../../utils/api'
import { hasToken } from '../../utils/request'

Page({
  data: {
    items: [],
    selectMode: false,
    loading: true
  },

  onLoad (options) {
    // select=1 表示从结算页进来选地址，选中后返回上一页
    this.setData({ selectMode: options.select === '1' })
    if (this.data.selectMode) {
      wx.setNavigationBarTitle({ title: '选择收货地址' })
    }
  },

  onShow () {
    if (!hasToken()) {
      wx.reLaunch({ url: '/pages/login/login' })
      return
    }
    this.load()
  },

  onPullDownRefresh () {
    this.load().then(() => wx.stopPullDownRefresh())
  },

  load () {
    return getAddressList()
      .then(list => {
        this.setData({
          items: (list || []).map(item => ({
            id: item.id,
            consignee: item.consignee,
            phone: item.phone,
            label: item.label,
            isDefault: item.isDefault === 1,
            fullAddress: (item.province || '') + (item.city || '')
              + (item.district || '') + (item.detail || '')
          })),
          loading: false
        })
      })
      .catch(() => this.setData({ loading: false }))
  },

  /** 选择模式下把选中的地址回传给上一页（结算页） */
  onPick (e) {
    if (!this.data.selectMode) return
    const id = Number(e.currentTarget.dataset.id)
    const picked = this.data.items.filter(item => item.id === id)[0]
    const pages = getCurrentPages()
    const prev = pages.length > 1 ? pages[pages.length - 2] : null
    if (prev && prev.setData) {
      prev.setData({ pickedAddressId: id, pickedAddress: picked || null })
    }
    wx.navigateBack()
  },

  onCreate () {
    wx.navigateTo({ url: '/pages/address/edit' })
  },

  onEdit (e) {
    wx.navigateTo({ url: '/pages/address/edit?id=' + e.currentTarget.dataset.id })
  },

  onSetDefault (e) {
    const id = Number(e.currentTarget.dataset.id)
    setDefaultAddress(id)
      .then(() => {
        wx.showToast({ title: '已设为默认', icon: 'none' })
        this.load()
      })
      .catch(() => {})
  },

  onDelete (e) {
    const id = Number(e.currentTarget.dataset.id)
    wx.showModal({
      title: '删除地址',
      content: '删除后不可恢复',
      confirmText: '删除',
      confirmColor: '#c8452b',
      success: res => {
        if (!res.confirm) return
        deleteAddress(id)
          .then(() => {
            wx.showToast({ title: '已删除', icon: 'none' })
            this.load()
          })
          .catch(() => {})
      }
    })
  },

  /** 阻止操作区的点击冒泡到整卡（否则会误触发选择） */
  noop () {}
})
