import { getNotifications, getUnreadCount, markNotificationRead, markAllNotificationsRead } from '../../utils/api'
import { hasToken } from '../../utils/request'

/**
 * 站内消息中心。
 *
 * 后端字段（NotificationVO）：id / type / typeText / title / content /
 * relatedId / readFlag / createTime。
 * 字段名从 VO 抄，不凭语义猜 —— 这个项目在 W12/W14 两次因为猜字段名，
 * 页面显示空白但编译测试全绿。
 */
Page({
  data: {
    tab: 'all',            // all | unread
    type: '',              // '' 全部 / 1 订单 / 2 优惠 / 3 系统
    list: [],
    unread: 0,
    loading: true,
    loadingMore: false,
    noMore: false,
    page: 1,
    pageSize: 20
  },

  onShow () {
    if (!hasToken()) {
      wx.reLaunch({ url: '/pages/login/login' })
      return
    }
    this.reload()
  },

  onPullDownRefresh () {
    this.reload().then(() => wx.stopPullDownRefresh())
  },

  onReachBottom () {
    if (this.data.noMore || this.data.loadingMore) return
    this.loadMore()
  },

  /** 切「全部 / 未读」。 */
  onTab (e) {
    const tab = e.currentTarget.dataset.tab
    if (tab === this.data.tab) return
    this.setData({ tab }, () => this.reload())
  },

  /** 切消息类型。 */
  onType (e) {
    const type = e.currentTarget.dataset.type
    if (type === this.data.type) return
    this.setData({ type }, () => this.reload())
  },

  reload () {
    this.setData({ page: 1, noMore: false })
    return Promise.all([this.loadList(true), this.loadUnread()])
      .catch(() => {})
      .finally(() => this.setData({ loading: false }))
  },

  loadList (reset) {
    // 后端 /notification/list 只接 type 与 readFlag，没有分页参数。
    // 一次拿全量（站内信量级很小），前端不再做翻页。
    const params = {}
    if (this.data.type !== '') params.type = Number(this.data.type)
    if (this.data.tab === 'unread') params.readFlag = false

    return getNotifications(params)
      .then(res => {
        // 后端可能返回数组，也可能返回 {items, total}，两种都兜住
        const raw = Array.isArray(res) ? res : ((res && res.items) || [])
        const mapped = raw.map(n => ({
          id: n.id,
          type: n.type,
          typeText: n.typeText || this.typeName(n.type),
          title: n.title || '通知',
          content: n.content || '',
          relatedId: n.relatedId,
          isRead: n.readFlag === true,
          timeText: this.timeText(n.createTime)
        }))

        this.setData({
          list: reset ? mapped : this.data.list.concat(mapped),
          noMore: raw.length < this.data.pageSize
        })
      })
      .catch(() => {})
  },

  loadMore () {
    this.setData({ loadingMore: true, page: this.data.page + 1 })
    this.loadList(false).finally(() => this.setData({ loadingMore: false }))
  },

  loadUnread () {
    return getUnreadCount()
      .then(n => {
        // 后端可能直接返回数字，也可能返回 {count: n}
        const c = typeof n === 'number' ? n : ((n && (n.count || n.unread)) || 0)
        this.setData({ unread: c })
        // 同步 tabBar 角标
        if (c > 0) {
          wx.setTabBarBadge({ index: 3, text: c > 99 ? '99+' : String(c) }).catch(() => {})
        } else {
          wx.removeTabBarBadge({ index: 3 }).catch(() => {})
        }
      })
      .catch(() => {})
  },

  typeName (type) {
    if (type === 1) return '订单'
    if (type === 2) return '优惠'
    return '系统'
  },

  /**
   * 后端给的是 ISO 格式（2026-12-11T16:06:13）。
   * 换成「刚刚 / 3 分钟前 / 昨天 16:06」这种更好扫读的说法。
   */
  timeText (raw) {
    if (!raw) return ''
    // iOS 不认 `2026-12-11 16:06:13` 这种带空格的格式，必须换成斜杠
    const t = new Date(String(raw).replace('T', ' ').replace(/-/g, '/'))
    if (isNaN(t.getTime())) return String(raw).slice(0, 16)

    const diff = Date.now() - t.getTime()
    if (diff < 60000) return '刚刚'
    if (diff < 3600000) return Math.floor(diff / 60000) + ' 分钟前'
    if (diff < 86400000) return Math.floor(diff / 3600000) + ' 小时前'

    const pad = n => (n < 10 ? '0' + n : n)
    const sameYear = t.getFullYear() === new Date().getFullYear()
    const date = (sameYear ? '' : t.getFullYear() + '-') + (t.getMonth() + 1) + '-' + t.getDate()
    return date + ' ' + pad(t.getHours()) + ':' + pad(t.getMinutes())
  },

  /** 点一条消息：先标已读，再按类型跳转。 */
  onOpen (e) {
    const item = e.currentTarget.dataset.item
    if (!item) return

    const actions = []
    if (!item.isRead) {
      actions.push(markNotificationRead(item.id).then(() => {
        const list = this.data.list.map(x => (x.id === item.id ? { ...x, isRead: true } : x))
        this.setData({ list, unread: Math.max(0, this.data.unread - 1) })
      }).catch(() => {}))
    }

    Promise.all(actions).then(() => {
      // 只有订单类消息能跳，其它类型的 relatedId 含义不同，不瞎跳
      if (item.type === 1 && item.relatedId) {
        wx.navigateTo({ url: '/pages/order/order?id=' + item.relatedId })
      }
    })
  },

  onReadAll () {
    if (this.data.unread === 0) {
      wx.showToast({ title: '没有未读消息', icon: 'none' })
      return
    }
    wx.showModal({
      title: '全部标为已读？',
      content: '共有 ' + this.data.unread + ' 条未读',
      success: res => {
        if (!res.confirm) return
        markAllNotificationsRead()
          .then(() => {
            wx.showToast({ title: '已全部已读', icon: 'success' })
            this.reload()
          })
          .catch(() => {})
      }
    })
  },

  goOrders () {
    wx.switchTab({ url: '/pages/orders/orders' })
  }
})
