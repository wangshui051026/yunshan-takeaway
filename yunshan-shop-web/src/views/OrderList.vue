<template>
  <AppShell>
    <div class="page">
      <!-- 深色控制带：把"今天有多少活"做成第一视觉锚点 -->
      <header class="hero" :class="{ 'is-flash': flash }">
        <span class="hero-glow" aria-hidden="true"></span>
        <span class="hero-lines" aria-hidden="true"></span>

        <div class="hero-main">
          <p class="hero-eyebrow">{{ today }}</p>
          <p class="hero-figure">
            <span class="hero-num tnum" :class="{ 'is-hot': counts[2] > 0 }">{{ counts[2] || 0 }}</span>
            <span class="hero-unit">笔待接单</span>
            <span class="hero-live" :class="'is-' + socketState" :title="'来单通道：' + socketText">
              <i class="live-dot" aria-hidden="true"></i>{{ socketText }}
            </span>
          </p>
          <p class="hero-sub">
            <template v-if="counts[2] > 0">
              最早一笔 <strong>{{ oldestWait }}</strong> 下单，接单后顾客侧状态会同步
            </template>
            <template v-else>
              待接单已清空，进行中 <strong>{{ ongoing }}</strong> 笔
            </template>
          </p>
        </div>

        <div class="hero-side">
          <div class="hero-actions">
            <button
              class="toggle"
              :class="{ 'is-on': autoRefresh }"
              :aria-pressed="autoRefresh"
              @click="toggleAuto"
            >
              <span class="track" aria-hidden="true"><span class="knob"></span></span>
              <span class="toggle-text">自动刷新</span>
            </button>

            <button class="btn hero-btn btn-sm ys-pressable" :disabled="refreshing" @click="load(true)">
              <svg
                class="refresh-ico"
                :class="{ spinning: refreshing }"
                viewBox="0 0 24 24" width="14" height="14" fill="none"
                stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"
              >
                <path d="M20 11a8 8 0 1 0-2.3 5.7" />
                <path d="M20 4v7h-7" />
              </svg>
              刷新
            </button>
          </div>
          <p class="hero-meta">更新于 <span class="tnum">{{ updatedAt }}</span></p>
        </div>
      </header>

      <!-- KPI：第一屏就能读出经营状态 -->
      <section class="kpis" aria-label="今日概览">
        <KpiCard label="进行中" :value="ongoing" unit="笔" tone="info" :index="1">
          <template #hint>派送中 {{ counts[4] || 0 }} 笔</template>
        </KpiCard>

        <KpiCard label="今日完成" :value="todayDone" unit="笔" tone="ok" :index="2">
          <template #hint>{{ todayDone > 0 ? '客单价 ¥' + money(avgTicket) : '今天还没完成单' }}</template>
        </KpiCard>

        <KpiCard label="今日营业额" :value="revenue" :decimals="2" unit="元" tone="ink" :index="3">
          <template #hint>已收款 {{ paidToday }} 笔</template>
        </KpiCard>
      </section>

      <!-- 订单板 -->
      <section class="board" aria-label="订单列表">
        <div class="board-head">
          <div class="chips" role="tablist" aria-label="按状态筛选">
            <button
              v-for="chip in chips"
              :key="chip.key"
              class="chip"
              :class="{ 'is-active': tab === chip.key }"
              role="tab"
              :aria-selected="tab === chip.key"
              @click="tab = chip.key"
            >
              {{ chip.label }}
              <span v-if="chip.count" class="chip-count tnum">{{ chip.count }}</span>
            </button>
          </div>

          <div class="search">
            <svg viewBox="0 0 24 24" width="15" height="15" fill="none" stroke="currentColor"
                 stroke-width="1.9" stroke-linecap="round" aria-hidden="true">
              <circle cx="11" cy="11" r="6.5" />
              <path d="M16 16l4.5 4.5" />
            </svg>
            <input
              v-model.trim="keyword"
              class="search-input"
              type="search"
              placeholder="搜索订单号 / 收货人 / 电话"
              aria-label="搜索订单"
            />
            <button v-if="keyword" class="search-clear" aria-label="清空搜索" @click="keyword = ''">×</button>
          </div>
        </div>

        <!-- 桌面表头 -->
        <div class="table-head" aria-hidden="true">
          <span>订单</span>
          <span>收货信息</span>
          <span class="ta-r">金额</span>
          <span>状态</span>
          <span class="ta-r">操作</span>
        </div>

        <!-- 首屏骨架 -->
        <div v-if="firstLoading" class="skeleton-list" aria-hidden="true">
          <div v-for="n in 4" :key="n" class="sk-row">
            <span class="sk" style="width: 150px"></span>
            <span class="sk" style="width: 220px"></span>
            <span class="sk" style="width: 80px"></span>
            <span class="sk" style="width: 72px"></span>
            <span class="sk" style="width: 130px"></span>
          </div>
        </div>

        <!-- 空状态 -->
        <div v-else-if="filtered.length === 0" class="empty">
          <div class="empty-mark" aria-hidden="true">
            <svg viewBox="0 0 48 48" width="40" height="40" fill="none" stroke="currentColor"
                 stroke-width="1.4" stroke-linecap="round" stroke-linejoin="round">
              <path d="M10 8h20l8 8v24a2 2 0 0 1-2 2H10a2 2 0 0 1-2-2V10a2 2 0 0 1 2-2z" />
              <path d="M29 8v9h9" />
              <path d="M16 26h16M16 33h10" />
            </svg>
          </div>
          <p class="empty-title">{{ emptyTitle }}</p>
          <p class="empty-sub">{{ emptySub }}</p>
          <button v-if="keyword" class="btn btn-ghost btn-sm ys-pressable" @click="keyword = ''">清空搜索</button>
          <button v-else class="btn btn-ghost btn-sm ys-pressable" @click="load(true)">刷新试试</button>
        </div>

        <!-- 订单行 -->
        <transition-group v-else name="row" tag="div" class="rows">
          <article
            v-for="(order, index) in filtered"
            :key="order.id"
            class="row"
            :class="[
              's' + order.status,
              {
                'ys-pulse-once': flashIds.includes(order.id),
                'ys-new-order': incomingId === order.id
              }
            ]"
            :style="{ '--i': Math.min(index, 8) }"
          >
            <div class="col-order">
              <span class="row-number mono">{{ order.number }}</span>
              <span class="row-time">
                {{ orderTime(order.orderTime) }}
                <span class="dot" aria-hidden="true"></span>
                {{ fromNow(order.orderTime) }}
              </span>
            </div>

            <div class="col-cust">
              <span class="row-name">{{ order.consignee }}<span class="sep-dot" aria-hidden="true"></span>{{ order.phone }}</span>
              <span class="row-addr" :title="order.address">{{ order.address }}</span>
            </div>

            <div class="col-amount">
              <span class="amount tnum">¥{{ money(order.amount) }}</span>
              <span v-if="order.remark" class="remark" :title="order.remark">{{ order.remark }}</span>
            </div>

            <div class="col-status">
              <StatusPill :status="order.status" :pulse="Number(order.status) === 2" />
            </div>

            <div class="col-actions">
              <button
                v-if="Number(order.status) === 2"
                class="btn btn-primary btn-sm ys-pressable"
                :disabled="actingId === order.id"
                @click="act(order, 'accept')"
              >接单</button>
              <button
                v-if="Number(order.status) === 2"
                class="btn btn-danger btn-sm ys-pressable"
                :disabled="actingId === order.id"
                @click="openReject(order)"
              >拒单</button>
              <button
                v-if="Number(order.status) === 3"
                class="btn btn-primary btn-sm ys-pressable"
                :disabled="actingId === order.id"
                @click="act(order, 'deliver')"
              >派送</button>
              <button
                v-if="Number(order.status) === 4"
                class="btn btn-primary btn-sm ys-pressable"
                :disabled="actingId === order.id"
                @click="act(order, 'complete')"
              >完成</button>
              <!-- 已接单/派送中也能退款：餐做坏了、骑手出事都得退，别只留拒单一条路 -->
              <button
                v-if="Number(order.status) === 3 || Number(order.status) === 4"
                class="btn btn-danger btn-sm ys-pressable"
                :disabled="actingId === order.id"
                @click="openRefund(order)"
              >退款</button>
              <button class="btn btn-quiet btn-sm ys-pressable" @click="openDetail(order)">详情</button>
            </div>
          </article>
        </transition-group>

        <footer class="board-foot">
          <span>共 <strong class="tnum">{{ filtered.length }}</strong> 笔</span>
          <span class="sep" aria-hidden="true"></span>
          <span>更新于 <span class="tnum">{{ updatedAt }}</span></span>
          <span class="foot-live">
            <i class="live" :class="{ 'is-idle': socketState !== 'online' }" aria-hidden="true"></i>
            {{ socketState === 'online' ? '来单实时推送' : '轮询兜底 · 10 秒' }}
          </span>
        </footer>
      </section>
    </div>

    <OrderDrawer
      :visible="drawerVisible"
      :order="drawerOrder"
      :items="drawerItems"
      :acting="!!actingId"
      @close="closeDrawer"
      @action="drawerAction"
    />

    <ReasonDialog
      :visible.sync="rejectVisible"
      :number="rejectOrder ? rejectOrder.number : ''"
      :loading="rejecting"
      @confirm="confirmReject"
    />

    <ReasonDialog
      :visible.sync="refundVisible"
      :number="refundOrder ? refundOrder.number : ''"
      title="确认退款"
      hint="将转为「已退款」，钱原路退回，厨房与骑手侧会同时收到停止指令。"
      label="退款原因"
      placeholder="例如：餐品出锅失败，已联系顾客致歉"
      confirm-text="确认退款"
      :loading="refunding"
      @confirm="confirmRefund"
    />
  </AppShell>
</template>

<script>
import AppShell from '../components/AppShell.vue'
import KpiCard from '../components/KpiCard.vue'
import StatusPill from '../components/StatusPill.vue'
import OrderDrawer from '../components/OrderDrawer.vue'
import ReasonDialog from '../components/ReasonDialog.vue'
import {
  listOrders, orderDetail, acceptOrder, rejectOrder, refundOrder, deliverOrder, completeOrder
} from '../api/shop'
import { money, orderTime, fromNow, isToday, clock, todayLabel } from '../utils/format'
import { toastSuccess } from '../utils/toast'
import { createShopSocket } from '../api/socket'

const ACTION_TEXT = {
  accept: '已接单',
  deliver: '已开始派送',
  complete: '订单已完成'
}

export default {
  name: 'OrderListView',
  components: { AppShell, KpiCard, StatusPill, OrderDrawer, ReasonDialog },
  data () {
    return {
      orders: [],
      loading: true,
      refreshing: false,
      autoRefresh: true,
      tab: '2',
      keyword: '',
      updatedAt: '—',
      timer: null,
      lastSignature: '',
      // 状态刚变化的订单 id（驱动 .ys-pulse-once）
      flashIds: [],
      // 刚推来的新订单 id（驱动 .ys-new-order，1.6s 后自动清）
      incomingId: null,
      actingId: null,
      drawerVisible: false,
      drawerOrder: {},
      drawerItems: [],
      rejectVisible: false,
      rejectOrder: null,
      rejecting: false,
      refundVisible: false,
      refundOrder: null,
      refunding: false,
      socketState: 'connecting',
      socket: null,
      flash: false
    }
  },
  computed: {
    today () {
      return todayLabel()
    },
    counts () {
      const result = { 1: 0, 2: 0, 3: 0, 4: 0, 5: 0, 6: 0, 7: 0 }
      this.orders.forEach(order => {
        const status = Number(order.status)
        result[status] = (result[status] || 0) + 1
      })
      return result
    },
    chips () {
      return [
        { key: '2', label: '待接单', count: this.counts[2] || 0 },
        { key: '3', label: '已接单', count: this.counts[3] || 0 },
        { key: '4', label: '派送中', count: this.counts[4] || 0 },
        { key: '5', label: '已完成', count: this.counts[5] || 0 },
        { key: 'all', label: '全部', count: this.orders.length }
      ]
    },
    filtered () {
      const keyword = this.keyword.toLowerCase()
      return this.orders.filter(order => {
        if (this.tab !== 'all' && Number(order.status) !== Number(this.tab)) {
          return false
        }
        if (!keyword) return true
        const haystack = [order.number, order.consignee, order.phone, order.address]
          .filter(Boolean)
          .join(' ')
          .toLowerCase()
        return haystack.indexOf(keyword) > -1
      })
    },
    firstLoading () {
      return this.loading && this.orders.length === 0
    },
    ongoing () {
      return (this.counts[3] || 0) + (this.counts[4] || 0)
    },
    oldestWait () {
      const pending = this.orders.filter(order => Number(order.status) === 2)
      if (!pending.length) return '—'
      const oldest = pending.reduce((acc, order) => {
        return new Date(String(order.orderTime).replace('T', ' ').replace(/-/g, '/')) < acc
          ? new Date(String(order.orderTime).replace('T', ' ').replace(/-/g, '/'))
          : acc
      }, new Date())
      return fromNow(oldest)
    },
    completedToday () {
      return this.orders.filter(order => Number(order.status) === 5 && isToday(order.completeTime))
    },
    todayDone () {
      return this.completedToday.length
    },
    paidToday () {
      return this.orders.filter(order => [2, 3, 4, 5].indexOf(Number(order.status)) > -1 && isToday(order.checkoutTime)).length
    },
    revenue () {
      const total = this.orders
        .filter(order => [2, 3, 4, 5].indexOf(Number(order.status)) > -1 && isToday(order.checkoutTime))
        .reduce((sum, order) => sum + Number(order.amount || 0), 0)
      return Math.round(total * 100) / 100
    },
    avgTicket () {
      return this.todayDone ? this.revenue / this.todayDone : 0
    },
    emptyTitle () {
      if (this.keyword) return '没有匹配的订单'
      if (this.tab === '2') return '待接单已清空'
      if (this.tab === 'all') return '还没有订单'
      return '这个状态下暂时没有订单'
    },
    socketText () {
      if (this.socketState === 'online') return '实时来单'
      if (this.socketState === 'connecting') return '连接中'
      if (this.socketState === 'paused') return '已暂停'
      return '重连中'
    },
    emptySub () {
      if (this.keyword) return '换个订单号、收货人或手机号试试'
      if (this.tab === '2') return '新订单会自动出现在这里'
      return '状态变化后会自动归位'
    }
  },
  created () {
    this.load(false)
    this.startTimer()
    this.initSocket()
    document.addEventListener('visibilitychange', this.onVisibility)
  },
  beforeDestroy () {
    this.stopTimer()
    if (this.socket) {
      this.socket.close()
      this.socket = null
    }
    document.removeEventListener('visibilitychange', this.onVisibility)
  },
  methods: {
    money,
    orderTime,
    fromNow,

    load (silent) {
      if (silent) {
        this.refreshing = true
      } else {
        this.loading = true
      }
      // 商家工作台是「实时看板」，只需要最近的一批订单，不需要无限翻页 ——
      // 找历史单该去后台的「订单监控」（那边有完整分页与关键字搜索）。
      // 取 50 条足够覆盖当天所有待处理单，还比原来硬编码的 200 条更省。
      return listOrders({ size: 50 })
        .then(page => {
          // 后端已改成游标分页：{items, nextCursor, hasMore}
          const next = (page && page.items) || []
          // 轮询时如果订单集合与状态都没变，跳过重新渲染（10 秒一次，避免无意义 diff）
          const signature = next.map(o => o.id + ':' + o.status + ':' + o.amount).join('|')
          if (signature !== this.lastSignature) {
            // 找出「状态变了」的订单 id，用来触发一次脉冲动画。
            // 为什么要精确定位而不是整表闪：10 秒轮询一次，若每次都闪，
            // 就成了持续干扰；只有真的变了才闪，才是「注意力引导」。
            const prevStatus = {}
            this.orders.forEach(o => { prevStatus[o.id] = o.status })
            const changed = next
              .filter(o => prevStatus[o.id] !== undefined && prevStatus[o.id] !== o.status)
              .map(o => o.id)

            this.lastSignature = signature
            this.orders = next
            this.flashChanged(changed)
          }
          this.updatedAt = clock()

          // 新来单高亮：等 DOM 更新完（让 .ys-new-order 先挂上）再定时清掉。
          // 用 $nextTick 而不是直接 setTimeout(0)：Vue 2 的 DOM 更新是异步的，
          // 立即清理会让类还没渲染就被移除，动画根本不播。
          if (this.incomingId != null) {
            const incoming = this.incomingId
            this.$nextTick(() => {
              setTimeout(() => {
                // 只有还是同一笔时才清，避免快速连单时把后一笔的高亮误清
                if (this.incomingId === incoming) this.incomingId = null
              }, 1700)
            })
          }
        })
        .catch(() => {})
        .finally(() => {
          this.loading = false
          this.refreshing = false
        })
    },

    /**
     * 给「状态刚变化」的订单加一次脉冲动画。
     *
     * 为什么用 id 列表而不是直接改 orders 里的对象：
     * orders 是后端返回的原样数组，往里塞 UI 字段会污染数据层。
     * 这里维护一个独立 Set，模板用 :class 判断，动画跑完自动移除。
     *
     * 为什么用 setTimeout 移除而不是 animationend：
     * 元素可能在不同时刻被 v-for 重建，animationend 不一定能挂上；
     * setTimeout 按已知时长（700ms）清理更稳。
     */
    flashChanged (ids) {
      if (!ids || !ids.length) return
      const next = new Set(this.flashIds)
      ids.forEach(id => next.add(id))
      this.flashIds = Array.from(next)
      setTimeout(() => {
        const left = this.flashIds.filter(id => !ids.includes(id))
        this.flashIds = left
      }, 760)
    },

    initSocket () {      this.socket = createShopSocket({
        onStatus: state => {
          this.socketState = state
        },
        onMessage: payload => {
          if (payload.type !== 'new-order') return
          // 来单：提示 + 立刻刷一次列表，并把控制带闪一下（轮询做不到"立刻"）
          toastSuccess(payload.consignee + ' 下了新单 ¥' + money(payload.amount))
          this.flash = true
          setTimeout(() => { this.flash = false }, 900)
          // 记住这笔单的 id，刷完列表后让那一行短暂高亮一次。
          // 与 flashChanged 的区别：flashChanged 是「状态变了」（脉冲描边），
          // 这个是「全新出现」（底色闪一下），两种语义不该共用同一个动画。
          this.incomingId = payload.orderId != null ? payload.orderId : null
          this.load(true)
        }
      })
    },

    startTimer () {
      this.stopTimer()
      this.timer = setInterval(() => {
        // 长连接在线时不轮询：两条通道同时刷会让列表闪、也白费请求
        if (this.socketState === 'online') return
        if (!document.hidden && this.autoRefresh) {
          this.load(true)
        }
      }, 10000)
    },

    stopTimer () {
      if (this.timer) {
        clearInterval(this.timer)
        this.timer = null
      }
    },

    toggleAuto () {
      this.autoRefresh = !this.autoRefresh
    },

    onVisibility () {
      if (!document.hidden && this.socket) {
        this.socket.resume()
      }
      if (!document.hidden && this.autoRefresh) {
        this.load(true)
      }
    },

    act (order, key) {
      if (this.actingId) return
      const request = { accept: acceptOrder, deliver: deliverOrder, complete: completeOrder }[key]
      if (!request) return
      this.actingId = order.id
      request(order.id)
        .then(() => {
          toastSuccess(ACTION_TEXT[key] + '：' + order.number)
          return this.load(true)
        })
        .then(() => {
          if (this.drawerVisible) {
            this.refreshDrawer()
          }
        })
        .catch(() => {})
        .finally(() => {
          this.actingId = null
        })
    },

    drawerAction (key) {
      if (!this.drawerOrder || !this.drawerOrder.id) return
      this.act(this.drawerOrder, key)
    },

    openRefund (order) {
      this.refundOrder = order
      this.refundVisible = true
    },
    confirmRefund (reason) {
      if (!this.refundOrder || this.refunding) return
      this.refunding = true
      refundOrder(this.refundOrder.id, reason)
        .then(() => {
          this.refundVisible = false
          toastSuccess('已退款 · ' + this.refundOrder.number)
          this.load(true)
        })
        .catch(() => {})
        .finally(() => {
          this.refunding = false
        })
    },
    openReject (order) {
      this.rejectOrder = order
      this.rejectVisible = true
    },

    confirmReject (reason) {
      if (!this.rejectOrder) return
      this.rejecting = true
      rejectOrder(this.rejectOrder.id, reason)
        .then(() => {
          toastSuccess('已拒单并退款：' + this.rejectOrder.number)
          this.rejectVisible = false
          this.rejectOrder = null
          return this.load(true)
        })
        .catch(() => {})
        .finally(() => {
          this.rejecting = false
        })
    },

    openDetail (order) {
      this.drawerVisible = true
      this.drawerOrder = order
      this.drawerItems = []
      this.refreshDrawer()
    },

    refreshDrawer () {
      const id = this.drawerOrder && this.drawerOrder.id
      if (!id) return
      orderDetail(id)
        .then(data => {
          if (!data) return
          this.drawerOrder = data.order || this.drawerOrder
          this.drawerItems = data.details || []
        })
        .catch(() => {})
    },

    closeDrawer () {
      this.drawerVisible = false
    }
  }
}
</script>

<style scoped>
.page {
  max-width: 1320px;
  margin: 0 auto;
}

/* ---------------- 深色控制带 ---------------- */
.hero {
  position: relative;
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: var(--space-6);
  padding: var(--space-6);
  border-radius: var(--r-2xl);
  background:
    radial-gradient(120% 150% at 86% 6%, #2b2119 0%, transparent 56%),
    linear-gradient(180deg, #1c1712 0%, var(--ink-900) 58%, #0f0c09 100%);
  color: #f6f1e9;
  overflow: hidden;
  isolation: isolate;
  box-shadow: var(--sh-lg), inset 0 1px 0 rgba(255, 255, 255, 0.06);
  animation: rise-in var(--duration-very-slow) var(--ease-smooth-out) both;
}

/* 点睛：一团缓慢漂移的朱橙光。全页只此一处，多则廉价 */
.hero-glow {
  position: absolute;
  right: -10%;
  top: -52%;
  width: 58%;
  aspect-ratio: 1;
  border-radius: 50%;
  background: radial-gradient(
    circle at 50% 50%,
    rgba(220, 98, 72, 0.38),
    rgba(200, 69, 43, 0.12) 46%,
    transparent 68%
  );
  filter: blur(26px);
  animation: glow-drift 20s var(--ease-in-out) infinite;
  z-index: -1;
}

/* 极细斜纹，让深色面有织物感，不是一块死黑 */
.hero-lines {
  position: absolute;
  inset: 0;
  background-image: repeating-linear-gradient(
    115deg,
    rgba(246, 241, 233, 0.05) 0 1px,
    transparent 1px 13px
  );
  -webkit-mask-image: linear-gradient(90deg, rgba(0, 0, 0, 0.85), transparent 72%);
  mask-image: linear-gradient(90deg, rgba(0, 0, 0, 0.85), transparent 72%);
  z-index: -1;
}

.hero-main {
  position: relative;
  min-width: 0;
}

.hero-eyebrow {
  font-size: var(--fs-micro);
  letter-spacing: 0.2em;
  text-transform: uppercase;
  color: rgba(246, 241, 233, 0.42);
}

.hero-figure {
  display: flex;
  align-items: baseline;
  gap: 10px;
  margin-top: 12px;
}

.hero-num {
  font-family: var(--font-serif);
  font-size: clamp(44px, 5.6vw, 72px);
  line-height: 0.9;
  font-weight: 600;
  letter-spacing: -0.045em;
  color: #fff;
  transition: color var(--duration-slow) var(--ease-smooth-out);
}

.hero-num.is-hot {
  color: #ff8f70;
  text-shadow: 0 0 32px rgba(220, 98, 72, 0.55);
}

.hero-unit {
  font-size: var(--fs-sm);
  color: rgba(246, 241, 233, 0.55);
}

.hero-live {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  margin-left: 4px;
  padding: 3px 9px;
  border-radius: var(--r-full);
  font-size: var(--fs-micro);
  letter-spacing: 0.06em;
  color: rgba(246, 241, 233, 0.75);
  background: rgba(246, 241, 233, 0.1);
  box-shadow: inset 0 0 0 1px rgba(246, 241, 233, 0.12);
}

.live-dot {
  width: 5px;
  height: 5px;
  border-radius: var(--r-full);
  background: rgba(246, 241, 233, 0.4);
}

/* 连接态只有三种：在线（呼吸）、连接中（慢闪）、断开（静止灰） */
.hero-live.is-online .live-dot {
  background: #ff8f70;
  animation: breathe 1.8s var(--ease-in-out) infinite;
}

.hero-live.is-connecting .live-dot {
  background: #f5c56b;
  animation: breathe 1.2s var(--ease-in-out) infinite;
}

.hero-live.is-offline .live-dot,
.hero-live.is-paused .live-dot {
  background: rgba(246, 241, 233, 0.34);
}

/* 来单瞬间：控制带外圈亮一下，眼角能捕捉到，但不刺眼 */
@keyframes hero-flash {
  0% { box-shadow: var(--sh-lg), 0 0 0 0 rgba(255, 143, 112, 0.55); }
  100% { box-shadow: var(--sh-lg), 0 0 0 18px rgba(255, 143, 112, 0); }
}

.hero.is-flash {
  animation: hero-flash 900ms var(--ease-smooth-out) 1;
}

.hero-sub {
  margin-top: 12px;
  font-size: var(--fs-sm);
  color: rgba(246, 241, 233, 0.5);
}

.hero-sub strong {
  color: #f6f1e9;
  font-weight: 650;
}

.hero-side {
  position: relative;
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 10px;
  flex: none;
}

.hero-actions {
  display: flex;
  align-items: center;
  gap: var(--space-3);
}

.hero-meta {
  font-size: var(--fs-micro);
  color: rgba(246, 241, 233, 0.46);
}

/* 深色面上的控件：靠透明白描边，不用灰底 */
.hero-btn {
  color: rgba(246, 241, 233, 0.82);
  background: rgba(246, 241, 233, 0.08);
  box-shadow: inset 0 0 0 1px rgba(246, 241, 233, 0.16);
}

.hero-btn:hover {
  color: #fff;
  background: rgba(246, 241, 233, 0.15);
  box-shadow: inset 0 0 0 1px rgba(246, 241, 233, 0.26);
}

.toggle {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  height: 32px;
  padding: 0 4px 0 2px;
  border-radius: var(--r-full);
  color: rgba(246, 241, 233, 0.42);
  font-size: var(--fs-sm);
  transition: color var(--duration-quick) var(--ease-smooth-out);
}

.toggle-text {
  padding-right: 6px;
}

.track {
  position: relative;
  width: 34px;
  height: 20px;
  border-radius: var(--r-full);
  background: rgba(246, 241, 233, 0.18);
  transition: background-color var(--duration-fast) var(--ease-smooth-out);
}

.knob {
  position: absolute;
  top: 3px;
  left: 3px;
  width: 14px;
  height: 14px;
  border-radius: var(--r-full);
  background: #f6f1e9;
  box-shadow: 0 1px 2px rgba(0, 0, 0, 0.3);
  /* 开关用带过冲的缓动，手感才"弹" */
  transition: transform var(--duration-fast) var(--ease-bounce);
}

.toggle.is-on {
  color: rgba(246, 241, 233, 0.85);
}

.toggle.is-on .track {
  background: var(--ok-600);
}

.toggle.is-on .knob {
  transform: translateX(14px);
}

.refresh-ico {
  transition: transform var(--duration-medium) var(--ease-smooth-out);
}

.refresh-ico.spinning {
  animation: spin 0.9s var(--ease-linear) infinite;
}

@keyframes spin {
  to { transform: rotate(360deg); }
}

/* ---------------- KPI ---------------- */
.kpis {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: var(--space-3);
  margin-top: var(--space-4);
}

/* ---------------- 订单板 ---------------- */
.board {
  margin-top: var(--space-5);
  background: var(--surface);
  border: 1px solid var(--line);
  border-radius: var(--r-xl);
  box-shadow: var(--sh-xs);
  overflow: hidden;
}

.board-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-4);
  padding: var(--space-4) var(--space-4) var(--space-3);
  border-bottom: 1px solid var(--line-soft);
}

.chips {
  display: flex;
  align-items: center;
  gap: 2px;
  padding: 3px;
  border-radius: var(--r-full);
  background: var(--surface-2);
  box-shadow: inset 0 0 0 1px var(--line-soft);
  overflow-x: auto;
  scrollbar-width: none;
}

.chips::-webkit-scrollbar {
  display: none;
}

.chip {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 34px;
  padding: 0 13px;
  border-radius: var(--r-full);
  font-size: 13px;
  font-weight: 550;
  color: var(--ink-500);
  white-space: nowrap;
  transition: background-color var(--dur-1) var(--ease-out-quart), color var(--dur-1) var(--ease-out-quart);
}

.chip:hover {
  background: rgba(255, 255, 255, 0.7);
  color: var(--ink-800);
}

/* 分段控件：选中项是浮起的白药丸，不是变色块 */
.chip.is-active {
  background: var(--card);
  color: var(--ink-900);
  box-shadow: 0 1px 2px rgba(20, 17, 14, 0.1), inset 0 0 0 1px rgba(20, 17, 14, 0.05);
}

.chip-count {
  min-width: 18px;
  height: 18px;
  padding: 0 5px;
  border-radius: var(--r-full);
  background: var(--neutral-050);
  color: var(--ink-500);
  font-size: 11px;
  font-weight: 650;
  display: inline-grid;
  place-items: center;
}

.chip.is-active .chip-count {
  background: var(--ember-050);
  color: var(--ember-700);
}

.search {
  position: relative;
  display: flex;
  align-items: center;
  gap: 8px;
  width: 268px;
  height: 36px;
  padding: 0 10px;
  border: 1px solid var(--line);
  border-radius: var(--r-full);
  background: var(--paper);
  color: var(--ink-400);
  transition: border-color var(--dur-1) var(--ease-out-quart), box-shadow var(--dur-2) var(--ease-out-quart);
}

.search:focus-within {
  border-color: var(--ember-400);
  box-shadow: 0 0 0 3px var(--ember-050);
}

.search-input {
  flex: 1;
  min-width: 0;
  height: 100%;
  border: 0;
  background: none;
  font-size: 13px;
  color: var(--ink-800);
  outline: none;
  -webkit-appearance: none;
}

.search-input::placeholder {
  color: var(--ink-300);
}

.search-input::-webkit-search-cancel-button {
  display: none;
}

.search-clear {
  width: 20px;
  height: 20px;
  border-radius: var(--r-full);
  display: grid;
  place-items: center;
  color: var(--ink-400);
  font-size: 15px;
  line-height: 1;
}

.search-clear:hover {
  background: var(--neutral-050);
  color: var(--ink-700);
}

/* 表头 */
.table-head {
  display: grid;
  grid-template-columns: minmax(168px, 1.15fr) minmax(180px, 1.35fr) 116px 100px 208px;
  gap: var(--space-4);
  padding: 10px var(--space-5);
  font-size: 11px;
  letter-spacing: 0.1em;
  text-transform: uppercase;
  color: var(--ink-300);
  border-bottom: 1px solid var(--line-soft);
}

.ta-r {
  text-align: right;
}

/* 行 */
.rows {
  position: relative;
}

.row {
  position: relative;
  display: grid;
  grid-template-columns: minmax(168px, 1.15fr) minmax(180px, 1.35fr) 116px 100px 208px;
  align-items: center;
  gap: var(--space-4);
  padding: 13px var(--space-5);
  border-bottom: 1px solid var(--line-soft);
  transition: background-color var(--dur-1) var(--ease-out-quart), box-shadow var(--dur-2) var(--ease-out-quart);
}

.row:last-child {
  border-bottom: 0;
}

.row:hover {
  background: var(--surface-2);
}

/* 左侧状态脊线：一眼扫出哪些要处理 */
.row::before {
  content: '';
  position: absolute;
  left: 0;
  top: 0;
  bottom: 0;
  width: 3px;
  background: var(--line-strong);
  transform: scaleY(0.72);
  transition: transform var(--dur-2) var(--ease-out-quart);
}

.row:hover::before {
  transform: scaleY(1);
}

.row.s2::before { background: var(--ember-500); }
.row.s3::before { background: var(--info-600); }
.row.s4::before { background: var(--ink-800); }
.row.s5::before { background: var(--ok-600); }
.row.s6::before { background: var(--line-strong); }
.row.s7::before { background: var(--danger-600); }
.row.s1::before { background: var(--warn-600); }

.col-order {
  display: flex;
  flex-direction: column;
  gap: 3px;
  min-width: 0;
}

.row-number {
  font-size: 13.5px;
  font-weight: 600;
  color: var(--ink-900);
  letter-spacing: -0.01em;
}

.row-time {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 11.5px;
  color: var(--ink-400);
}

.dot {
  width: 3px;
  height: 3px;
  border-radius: var(--r-full);
  background: var(--ink-300);
}

.col-cust {
  display: flex;
  flex-direction: column;
  gap: 3px;
  min-width: 0;
}

.row-name {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  color: var(--ink-800);
  font-weight: 550;
}

.sep-dot {
  width: 3px;
  height: 3px;
  border-radius: var(--r-full);
  background: var(--ink-300);
}

.row-addr {
  font-size: 12px;
  color: var(--ink-400);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  max-width: 100%;
}

.col-amount {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 3px;
}

.amount {
  font-family: var(--font-serif);
  font-size: 17px;
  font-weight: 600;
  color: var(--ink-900);
  letter-spacing: -0.01em;
}

.remark {
  font-size: 11px;
  color: var(--warn-700);
  background: var(--warn-050);
  border-radius: var(--r-full);
  padding: 1px 7px;
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.col-status {
  display: flex;
}

.col-actions {
  display: flex;
  justify-content: flex-end;
  align-items: center;
  gap: 4px;
}

/* 行进出场 */
.row-enter-active {
  transition:
    opacity var(--dur-3) var(--ease-out-quart),
    transform var(--dur-3) var(--ease-out-quart);
  transition-delay: calc(var(--i, 0) * 26ms);
}

.row-enter {
  opacity: 0;
  transform: translateY(6px);
}

.row-leave-active {
  position: absolute;
  left: 0;
  right: 0;
  transition: opacity var(--dur-2) var(--ease-in-quad), transform var(--dur-2) var(--ease-in-quad);
  pointer-events: none;
}

.row-leave-to {
  opacity: 0;
  transform: translateX(12px);
}

.row-move {
  transition: transform var(--dur-3) var(--ease-out-quart);
}

/* 骨架 */
.skeleton-list {
  padding: var(--space-2) 0;
}

.sk-row {
  display: flex;
  align-items: center;
  gap: var(--space-4);
  padding: 16px var(--space-5);
}

.sk {
  height: 12px;
  border-radius: var(--r-full);
  background: linear-gradient(90deg, var(--surface-2), var(--paper-deep), var(--surface-2));
  background-size: 200% 100%;
  animation: shimmer 1.4s var(--ease-in-out) infinite;
}

@keyframes shimmer {
  0% { background-position: 200% 0; }
  100% { background-position: -200% 0; }
}

/* 空状态 */
.empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
  padding: var(--space-8) var(--space-5);
  text-align: center;
}

.empty-mark {
  color: var(--line-strong);
  margin-bottom: 4px;
}

.empty-title {
  font-size: 15px;
  font-weight: 600;
  color: var(--ink-700);
}

.empty-sub {
  font-size: 12.5px;
  color: var(--ink-400);
  margin-bottom: 8px;
}

/* 底部 */
.board-foot {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 11px var(--space-5);
  background: var(--surface-2);
  border-top: 1px solid var(--line-soft);
  font-size: 12px;
  color: var(--ink-400);
}

.board-foot strong {
  color: var(--ink-700);
  font-weight: 650;
}

.sep {
  width: 1px;
  height: 11px;
  background: var(--line-strong);
}

.foot-live {
  margin-left: auto;
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.foot-live .is-idle {
  background: var(--ink-300);
  box-shadow: none;
}

.live {
  width: 6px;
  height: 6px;
  border-radius: var(--r-full);
  background: var(--ok-600);
  animation: breathe 2.4s var(--ease-in-out) infinite;
}

@keyframes breathe {
  0%, 100% { opacity: 1; }
  50% { opacity: 0.35; }
}

/* ---------------- 响应式 ---------------- */
@media (max-width: 1040px) {
  .table-head {
    display: none;
  }

  .row {
    grid-template-columns: minmax(0, 1fr) 96px;
    grid-template-areas:
      'order status'
      'cust cust'
      'amount actions';
    row-gap: 10px;
    padding: var(--space-4) var(--space-4) var(--space-4) var(--space-5);
  }

  .col-order { grid-area: order; }
  .col-cust { grid-area: cust; }
  .col-status { grid-area: status; justify-content: flex-end; }
  .col-amount { grid-area: amount; align-items: flex-start; }
  .col-actions { grid-area: actions; }
}

@media (max-width: 640px) {
  .hero {
    flex-direction: column;
    align-items: stretch;
    gap: var(--space-4);
    padding: var(--space-5);
    border-radius: var(--r-xl);
  }

  .hero-glow {
    right: -26%;
    top: -34%;
    width: 92%;
  }

  .hero-side {
    align-items: flex-start;
  }

  .hero-actions {
    width: 100%;
    justify-content: space-between;
  }

  .kpis {
    grid-template-columns: minmax(0, 1fr);
    gap: var(--space-2);
  }

  .board {
    margin-top: var(--space-4);
    border-radius: var(--r-lg);
  }

  .board-head {
    flex-direction: column;
    align-items: stretch;
    gap: var(--space-3);
  }

  .search {
    width: 100%;
  }

  .row {
    padding: var(--space-4);
  }

  .foot-live {
    display: none;
  }

  .board-foot {
    flex-wrap: wrap;
  }
}
</style>
