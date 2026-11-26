<template>
  <div class="layout">
    <header class="topbar">
      <div class="brand">
        <span class="brand-mark">云膳</span>
        <span class="brand-text">商家端 · 订单处理</span>
      </div>
      <div class="right">
        <el-switch v-model="autoRefresh" active-text="自动刷新(8s)" @change="toggleTimer" />
        <el-button type="text" icon="el-icon-refresh" @click="load">立即刷新</el-button>
        <span class="who">{{ shopName }}</span>
        <el-button type="text" @click="logout">退出</el-button>
      </div>
    </header>

    <main class="content">
      <el-card shadow="never" class="panel">
        <el-tabs v-model="activeTab" @tab-click="load">
          <el-tab-pane label="待接单" name="2" />
          <el-tab-pane label="已接单" name="3" />
          <el-tab-pane label="派送中" name="4" />
          <el-tab-pane label="已完成" name="5" />
          <el-tab-pane label="全部" name="all" />
        </el-tabs>

        <el-table :data="orders" v-loading="loading" stripe style="width: 100%" empty-text="当前没有订单">
          <el-table-column prop="number" label="订单号" width="185" />
          <el-table-column label="收货信息" min-width="250">
            <template slot-scope="scope">
              <div class="strong">{{ scope.row.consignee }} · {{ scope.row.phone }}</div>
              <div class="muted">{{ scope.row.address }}</div>
            </template>
          </el-table-column>
          <el-table-column label="金额" width="100" align="right">
            <template slot-scope="scope">
              <span class="amount">¥{{ money(scope.row.amount) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="下单时间" width="165">
            <template slot-scope="scope">{{ time(scope.row.orderTime) }}</template>
          </el-table-column>
          <el-table-column label="状态" width="95">
            <template slot-scope="scope">
              <el-tag :type="tagType(scope.row.status)" size="small">{{ statusText(scope.row.status) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="240">
            <template slot-scope="scope">
              <el-button v-if="scope.row.status === 2" type="success" size="mini" @click="accept(scope.row)">接单</el-button>
              <el-button v-if="scope.row.status === 2" type="danger" size="mini" plain @click="reject(scope.row)">拒单</el-button>
              <el-button v-if="scope.row.status === 3" type="primary" size="mini" @click="deliver(scope.row)">派送</el-button>
              <el-button v-if="scope.row.status === 4" type="success" size="mini" @click="complete(scope.row)">完成</el-button>
              <el-button type="text" size="mini" @click="openDetail(scope.row)">详情</el-button>
            </template>
          </el-table-column>
        </el-table>

        <div class="footer-tip">
          共 {{ orders.length }} 笔 · 状态流转一律由后端条件更新保证，重复点击不会串状态
        </div>
      </el-card>
    </main>

    <el-dialog title="订单详情" :visible.sync="detailVisible" width="640px">
      <div v-if="detail.order" class="detail">
        <el-descriptions :column="2" border size="small">
          <el-descriptions-item label="订单号">{{ detail.order.number }}</el-descriptions-item>
          <el-descriptions-item label="状态">
            <el-tag :type="tagType(detail.order.status)" size="mini">{{ detail.statusText }}</el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="收货人">{{ detail.order.consignee }} · {{ detail.order.phone }}</el-descriptions-item>
          <el-descriptions-item label="金额">¥{{ money(detail.order.amount) }}</el-descriptions-item>
          <el-descriptions-item label="地址" :span="2">{{ detail.order.address }}</el-descriptions-item>
          <el-descriptions-item label="备注" :span="2">{{ detail.order.remark || '无' }}</el-descriptions-item>
          <el-descriptions-item label="下单时间">{{ time(detail.order.orderTime) }}</el-descriptions-item>
          <el-descriptions-item label="支付时间">{{ time(detail.order.checkoutTime) || '—' }}</el-descriptions-item>
        </el-descriptions>

        <el-table :data="detail.details" size="mini" style="margin-top: 14px">
          <el-table-column prop="name" label="菜品" />
          <el-table-column prop="flavor" label="口味" width="110">
            <template slot-scope="scope">{{ scope.row.flavor || '—' }}</template>
          </el-table-column>
          <el-table-column prop="number" label="数量" width="70" align="center" />
          <el-table-column label="小计" width="90" align="right">
            <template slot-scope="scope">¥{{ money(scope.row.amount) }}</template>
          </el-table-column>
        </el-table>
      </div>
      <span slot="footer">
        <el-button @click="detailVisible = false">关闭</el-button>
      </span>
    </el-dialog>
  </div>
</template>

<script>
import {
  listOrders, orderDetail, acceptOrder, rejectOrder, deliverOrder, completeOrder
} from '../api/shop'
import { TOKEN_KEY, NAME_KEY } from '../api/request'

const STATUS_TEXT = {
  1: '待付款',
  2: '待接单',
  3: '已接单',
  4: '派送中',
  5: '已完成',
  6: '已取消',
  7: '已退款'
}

const STATUS_TAG = {
  1: 'info',
  2: 'warning',
  3: 'primary',
  4: '',
  5: 'success',
  6: 'info',
  7: 'danger'
}

export default {
  name: 'OrderListView',
  data () {
    return {
      activeTab: '2',
      orders: [],
      loading: false,
      autoRefresh: true,
      timer: null,
      detailVisible: false,
      detail: {},
      shopName: localStorage.getItem(NAME_KEY) || '商家'
    }
  },
  created () {
    this.load()
    this.startTimer()
  },
  beforeDestroy () {
    this.stopTimer()
  },
  methods: {
    statusText (status) {
      return STATUS_TEXT[status] || ('状态' + status)
    },
    tagType (status) {
      return STATUS_TAG[status] === undefined ? 'info' : STATUS_TAG[status]
    },
    money (value) {
      const num = Number(value)
      return isNaN(num) ? '0.00' : num.toFixed(2)
    },
    time (value) {
      if (!value) return ''
      return String(value).replace('T', ' ').substring(0, 19)
    },
    currentStatus () {
      return this.activeTab === 'all' ? null : Number(this.activeTab)
    },
    load () {
      this.loading = true
      listOrders(this.currentStatus())
        .then(data => {
          this.orders = data || []
        })
        .catch(() => {})
        .finally(() => {
          this.loading = false
        })
    },
    startTimer () {
      this.stopTimer()
      this.timer = setInterval(this.load, 8000)
    },
    stopTimer () {
      if (this.timer) {
        clearInterval(this.timer)
        this.timer = null
      }
    },
    toggleTimer (value) {
      if (value) {
        this.startTimer()
      } else {
        this.stopTimer()
      }
    },
    accept (row) {
      acceptOrder(row.id)
        .then(() => {
          this.$message.success('已接单：' + row.number)
          this.load()
        })
        .catch(() => {})
    },
    reject (row) {
      this.$prompt('请填写拒单原因（会写入订单并模拟退款）', '拒单确认', {
        confirmButtonText: '确认拒单',
        cancelButtonText: '取消',
        inputPlaceholder: '例如：菜品已售完',
        inputValidator: value => (value && value.trim() ? true : '原因不能为空')
      })
        .then(({ value }) => rejectOrder(row.id, value.trim()))
        .then(() => {
          this.$message.success('已拒单并退款：' + row.number)
          this.load()
        })
        .catch(() => {})
    },
    deliver (row) {
      deliverOrder(row.id)
        .then(() => {
          this.$message.success('已开始派送：' + row.number)
          this.load()
        })
        .catch(() => {})
    },
    complete (row) {
      completeOrder(row.id)
        .then(() => {
          this.$message.success('订单已完成：' + row.number)
          this.load()
        })
        .catch(() => {})
    },
    openDetail (row) {
      orderDetail(row.id)
        .then(data => {
          this.detail = data || {}
          this.detailVisible = true
        })
        .catch(() => {})
    },
    logout () {
      localStorage.removeItem(TOKEN_KEY)
      localStorage.removeItem(NAME_KEY)
      this.$router.replace('/login')
    }
  }
}
</script>

<style scoped>
.layout {
  min-height: 100%;
  display: flex;
  flex-direction: column;
}

.topbar {
  height: 56px;
  background: #fff;
  border-bottom: 1px solid #ebeef5;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 22px;
}

.brand {
  display: flex;
  align-items: center;
}

.brand-mark {
  background: #ff7a45;
  color: #fff;
  font-size: 13px;
  font-weight: 700;
  padding: 5px 9px;
  border-radius: 6px;
  margin-right: 10px;
  letter-spacing: 1px;
}

.brand-text {
  font-size: 15px;
  color: #1f2d3d;
  font-weight: 600;
}

.right {
  display: flex;
  align-items: center;
  gap: 16px;
}

.who {
  font-size: 13px;
  color: #606266;
}

.content {
  flex: 1;
  padding: 18px 22px 30px;
}

.panel {
  border-radius: 10px;
}

.strong {
  font-weight: 600;
  color: #303133;
}

.muted {
  font-size: 12px;
  color: #909399;
  margin-top: 2px;
}

.amount {
  color: #f56c6c;
  font-weight: 700;
}

.footer-tip {
  margin-top: 12px;
  font-size: 12px;
  color: #a8abb2;
  text-align: right;
}

.detail {
  padding: 0 4px;
}
</style>
