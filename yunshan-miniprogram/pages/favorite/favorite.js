import { getFavorites, toggleFavorite, getBrowseHistory, clearBrowseHistory } from '../../utils/api'
import { hasToken } from '../../utils/request'
import { money } from '../../utils/format'

Page({
  data: {
    tab: 'favorite',
    favorites: [],
    history: [],
    loading: true
  },

  onShow () {
    if (!hasToken()) {
      wx.reLaunch({ url: '/pages/login/login' })
      return
    }
    this.load()
  },

  onTab (e) {
    const tab = e.currentTarget.dataset.tab
    if (tab === this.data.tab) return
    this.setData({ tab })
  },

  load () {
    this.setData({ loading: true })
    return Promise.all([this.loadFavorites(), this.loadHistory()])
      .catch(() => {})
      .finally(() => this.setData({ loading: false }))
  },

  loadFavorites () {
    return getFavorites()
      .then(list => {
        const favorites = (list || []).map(f => ({
          id: f.id,
          targetType: f.targetType,
          targetId: f.targetId,
          name: f.name,
          image: f.image,
          priceText: money(f.price),
          onSale: f.onSale !== false,
          typeText: f.targetType === 2 ? '套餐' : '菜品'
        }))
        this.setData({ favorites })
      })
      .catch(() => {})
  },

  loadHistory () {
    return getBrowseHistory(30)
      .then(list => {
        const history = (list || []).map(h => ({
          id: h.id,
          targetType: h.targetType,
          targetId: h.targetId,
          name: h.name,
          image: h.image,
          priceText: money(h.price),
          timeText: this.timeText(h.viewTime)
        }))
        this.setData({ history })
      })
      .catch(() => {})
  },

  timeText (raw) {
    if (!raw) return ''
    const s = String(raw).replace('T', ' ')
    return s.length >= 16 ? s.slice(0, 16) : s
  },

  openItem (e) {
    const { type, id } = e.currentTarget.dataset
    const url = type === 2
      ? '/pages/setmeal/setmeal?id=' + id
      : '/pages/dish/dish?id=' + id
    wx.navigateTo({ url })
  },

  onUnfavorite (e) {
    const item = e.currentTarget.dataset.item
    toggleFavorite(item.targetType, item.targetId)
      .then(() => {
        wx.showToast({ title: '已取消收藏', icon: 'none' })
        this.loadFavorites()
      })
      .catch(() => {})
  },

  onClearHistory () {
    wx.showModal({
      title: '清空浏览记录？',
      content: '清空后不影响收藏',
      confirmColor: '#c8452b',
      success: res => {
        if (!res.confirm) return
        clearBrowseHistory()
          .then(() => {
            this.setData({ history: [] })
            wx.showToast({ title: '已清空', icon: 'success' })
          })
          .catch(() => {})
      }
    })
  },

  goMenu () {
    wx.switchTab({ url: '/pages/menu/menu' })
  }
})
