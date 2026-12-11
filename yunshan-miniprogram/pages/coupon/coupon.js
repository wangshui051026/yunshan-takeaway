import { getCouponCenter, receiveCoupon, getMyCoupons } from '../../utils/api'
import { hasToken } from '../../utils/request'
import { money } from '../../utils/format'

Page({
  data: {
    tab: 'center',
    loading: true,
    mineLoading: false,
    center: [],
    mine: [],
    stats: { available: 0, expiringSoon: 0 },
    mineStatus: 1,
    filters: [
      { value: 1, label: '未使用' },
      { value: 2, label: '已使用' },
      { value: 3, label: '已过期' }
    ],
    emptyMineText: '还没有券'
  },

  onShow () {
    if (!hasToken()) {
      wx.reLaunch({ url: '/pages/login/login' })
      return
    }
    this.loadCenter()
    this.loadMine()
  },

  onPullDownRefresh () {
    Promise.all([this.loadCenter(), this.loadMine()])
      .then(() => wx.stopPullDownRefresh())
      .catch(() => wx.stopPullDownRefresh())
  },

  onTab (e) {
    const tab = e.currentTarget.dataset.tab
    if (tab === this.data.tab) return
    this.setData({ tab })
    if (tab === 'mine') this.loadMine()
  },

  onFilter (e) {
    const status = Number(e.currentTarget.dataset.status)
    if (status === this.data.mineStatus) return
    this.setData({ mineStatus: status })
    this.loadMine()
  },

  loadCenter () {
    return getCouponCenter()
      .then(list => {
        const center = (list || []).map(this.shapeTemplate)
        this.setData({ center, loading: false })
      })
      .catch(() => {
        this.setData({ loading: false })
      })
  },

  /**
   * 把后端模板形状转成页面要的。
   *
   * 为什么要转：后端返回的是原始数值（discount: 10, discountRate: 0.85），
   * 页面要显示「10」「8.5」这种。转换放在这里而不是 wxml 里，
   * 因为 wxml 里做运算既不好读也不好调试。
   */
  shapeTemplate (t) {
    const rate = t.discountRate == null ? null : Number(t.discountRate)
    return {
      id: t.id,
      name: t.name,
      type: t.type,
      discountText: money(t.discount),
      rateText: rate == null ? '' : (Number.isInteger(rate * 10) ? String(rate * 10) : (rate * 10).toFixed(1)),
      condText: this.condText(t),
      description: t.description,
      validDays: t.validDays,
      totalCount: t.totalCount || 0,
      remainCount: Math.max(0, (t.totalCount || 0) - (t.issuedCount || 0)),
      received: !!t.received,
      receivedCount: t.receivedCount || 0,
      soldOut: t.totalCount > 0 && (t.issuedCount || 0) >= t.totalCount
    }
  },

  condText (t) {
    if (t.type === 3) return '无门槛'
    const th = money(t.threshold)
    if (t.type === 2) return '满 ' + th + ' 可用'
    return '满 ' + th + ' 可用'
  },

  loadMine () {
    this.setData({ mineLoading: true })
    return getMyCoupons(this.data.mineStatus)
      .then(list => {
        const mine = (list || []).map(this.shapeCoupon)
        this.computeStats(mine)
        this.setData({ mine, mineLoading: false, emptyMineText: this.emptyText() })
      })
      .catch(() => {
        this.setData({ mineLoading: false })
      })
  },

  shapeCoupon (c) {
    const rate = c.discountRate == null ? null : Number(c.discountRate)
    const expire = c.expireTime ? this.parseTime(c.expireTime) : null
    const now = Date.now()
    const days = expire ? Math.ceil((expire - now) / 86400000) : 0
    return {
      id: c.id,
      name: c.name,
      type: c.type,
      status: c.status,
      discountText: money(c.discount),
      rateText: rate == null ? '' : (Number.isInteger(rate * 10) ? String(rate * 10) : (rate * 10).toFixed(1)),
      condText: this.condText(c),
      scopeText: this.scopeText(c),
      expireText: expire ? this.expireText(days, c.expireTime) : '',
      expireSoon: c.status === 1 && days >= 0 && days <= 3
    }
  },

  scopeText (c) {
    if (c.scope === 2) return '指定分类可用'
    if (c.scope === 3) return '指定菜品可用'
    return '全店通用'
  },

  expireText (days, raw) {
    if (days < 0) return '已过期'
    if (days === 0) return '今天到期'
    if (days <= 3) return days + ' 天后到期'
    return '有效期至 ' + String(raw).slice(0, 10)
  },

  /**
   * 解析后端时间。
   *
   * iOS 的 Date 不认 "2026-12-10 13:25:23"（空格分隔），
   * 必须换成 "2026/12/10 13:25:23" 或 ISO 的 T 分隔。
   * 这个坑在小程序里踩过很多次。
   */
  parseTime (raw) {
    if (!raw) return 0
    const s = String(raw).replace(/-/g, '/').replace('T', ' ')
    return new Date(s).getTime()
  },

  computeStats (mine) {
    let available = 0
    let expiringSoon = 0
    mine.forEach(c => {
      if (c.status === 1) {
        available++
        if (c.expireSoon) expiringSoon++
      }
    })
    this.setData({ stats: { available, expiringSoon } })
  },

  emptyText () {
    const s = this.data.mineStatus
    if (s === 2) return '还没有用过券'
    if (s === 3) return '没有过期的券'
    return '还没有可用的券'
  },

  onReceive (e) {
    const id = Number(e.currentTarget.dataset.id)
    receiveCoupon(id)
      .then(() => {
        wx.showToast({ title: '领取成功', icon: 'success' })
        // 只刷新这一张的领用状态，不整表重拉 —— 领一张券不该让列表闪一下
        const center = this.data.center.map(c => {
          if (c.id !== id) return c
          const receivedCount = (c.receivedCount || 0) + 1
          return { ...c, received: true, receivedCount }
        })
        this.setData({ center })
        this.loadMine()
      })
      .catch(() => {})
  },

  goMenu () {
    wx.switchTab({ url: '/pages/menu/menu' })
  }
})
