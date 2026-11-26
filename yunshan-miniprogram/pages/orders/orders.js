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

Page({
  data: {
    filters: FILTERS,
    activeFilter: 'all',
    all: [],
    list: [],
    loading: true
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
    return getOrders()
      .then(rows => {
        const all = (rows || []).map(order => ({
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
        this.setData({ all, loading: false })
        this.applyFilter()
      })
      .catch(() => this.setData({ loading: false }))
  },

  onFilter (e) {
    this.setData({ activeFilter: e.currentTarget.dataset.key })
    this.applyFilter()
  },

  applyFilter () {
    const key = this.data.activeFilter
    let list = this.data.all
    if (key === 'ongoing') {
      list = list.filter(order => order.status === 3 || order.status === 4)
    } else if (key !== 'all') {
      list = list.filter(order => order.status === Number(key))
    }
    this.setData({ list })
  },

  openOrder (e) {
    const id = e.currentTarget.dataset.id
    wx.navigateTo({ url: '/pages/order/order?id=' + id })
  }
})
