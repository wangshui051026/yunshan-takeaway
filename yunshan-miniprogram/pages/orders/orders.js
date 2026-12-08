import { getOrders } from '../../utils/api'
import { hasToken } from '../../utils/request'
import { money, statusText, statusClass, timeText } from '../../utils/format'

const FILTERS = [
  { key: 'all', label: '全部' },
  { key: '1', label: '待付款' },
  { key: '2', label: '待接单' },
  { key: 'ongoing', label: '进行中' },
  { key: '5', label: '已完成' }
]

const ACTIONS = {
  1: '去支付',
  2: '等商家接单',
  3: '商家已接单',
  4: '正在派送',
  5: '已完成',
  6: '已取消',
  7: '已退款'
}

/** 每页条数。20 条足够填满一屏，又不至于第一次进页面就拉太多。 */
const PAGE_SIZE = 20

Page({
  data: {
    filters: FILTERS,
    activeFilter: 'all',
    list: [],
    loading: true,
    /** 上拉加载中：防止 onReachBottom 连发多次请求 */
    loadingMore: false,
    hasMore: false,
    /** 下一批的游标；null 表示没有更多 */
    cursor: null,
    /** 已加载条数，给「已加载 N 笔」用 */
    total: 0
  },

  onShow () {
    if (!hasToken()) {
      wx.reLaunch({ url: '/pages/login/login' })
      return
    }
    this.load(true)
  },

  onPullDownRefresh () {
    this.load(true).then(() => wx.stopPullDownRefresh())
  },

  /** 触底加载下一页 */
  onReachBottom () {
    if (!this.data.hasMore || this.data.loadingMore || this.data.loading) return
    this.load(false)
  },

  /**
   * 加载订单。
   *
   * @param reset true = 从第一页重来（切筛选/下拉刷新）；false = 接着翻
   */
  load (reset) {
    if (reset) {
      this.setData({ loading: true, cursor: null })
    } else {
      this.setData({ loadingMore: true })
    }

    const status = this.statusParam(this.data.activeFilter)
    const cursor = reset ? null : this.data.cursor

    return getOrders(status, cursor, PAGE_SIZE)
      .then(page => {
        const rows = (page && page.items) || []
        const mapped = rows.map(order => ({
          id: order.id,
          number: order.number,
          status: Number(order.status),
          statusText: statusText(order.status),
          statusClass: statusClass(order.status),
          amountText: money(order.amount),
          timeText: timeText(order.orderTime),
          address: order.address,
          actionText: ACTIONS[order.status] || '查看详情'
        }))

        const list = reset ? mapped : this.data.list.concat(mapped)
        this.setData({
          list,
          total: list.length,
          // 全局 Jackson 配了 non_null，没有更多时 nextCursor 字段会整个省略
          cursor: (page && page.nextCursor) || null,
          hasMore: !!(page && page.hasMore),
          loading: false,
          loadingMore: false
        })
      })
      .catch(() => this.setData({ loading: false, loadingMore: false }))
  },

  /**
   * 筛选键 → 后端 status 参数。
   *
   * 「进行中」= 3 已接单 + 4 派送中，后端支持逗号分隔多状态（{@code status=3,4}），
   * 一次查完。之前的做法是前端 filter，但游标分页下翻页后数据不全，筛选会失效。
   */
  statusParam (key) {
    if (key === 'all') return null
    if (key === 'ongoing') return '3,4'
    return key
  },

  onFilter (e) {
    const key = e.currentTarget.dataset.key
    if (key === this.data.activeFilter) return
    this.setData({ activeFilter: key, list: [] })
    this.load(true)
  },

  openOrder (e) {
    const id = e.currentTarget.dataset.id
    wx.navigateTo({ url: '/pages/order/order?id=' + id })
  }
})
