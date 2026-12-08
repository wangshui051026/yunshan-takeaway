<template>
  <AppShell active="orders">
    <div class="page">
      <header class="hero">
        <span class="aura" aria-hidden="true"></span>

        <div class="hero-lead">
          <p class="eyebrow">订单监控</p>
          <div class="hero-num-row">
            <span class="hero-num">{{ total }}</span>
            <div class="hero-num-side">
              <span class="hero-unit">笔订单</span>
              <span class="hero-sub">
                全部商家<span class="dot">·</span>只读视图
              </span>
            </div>
          </div>
        </div>

        <div class="hero-actions">
          <label class="search">
            <svg viewBox="0 0 24 24" width="15" height="15" fill="none" stroke="currentColor"
                 stroke-width="1.8" stroke-linecap="round">
              <circle cx="11" cy="11" r="6.5" /><path d="M16 16l4.5 4.5" />
            </svg>
            <input v-model="keyword" type="search" placeholder="订单号 / 收货人 / 手机号" @keyup.enter="reload" />
          </label>
          <button class="btn-ghost ys-pressable" type="button" :disabled="loading" @click="reload">
            {{ loading ? '查询中…' : '查询' }}
          </button>
        </div>
      </header>

      <!-- 7 态分布：不受筛选影响，永远显示全局 -->
      <div class="dist" aria-label="状态分布">
        <button
          type="button"
          class="dist-item"
          :class="{ 'is-active': status === null }"
          @click="pickStatus(null)"
        >
          <span class="dist-label">全部</span>
          <span class="dist-num tnum">{{ sumCount }}</span>
        </button>
        <button
          v-for="s in statusCounts"
          :key="s.status"
          type="button"
          class="dist-item"
          :class="{ 'is-active': status === s.status, 'is-zero': !s.count }"
          @click="pickStatus(s.status)"
        >
          <span class="dist-label">{{ s.statusText }}</span>
          <span class="dist-num tnum">{{ s.count }}</span>
        </button>
      </div>

      <section class="board" aria-label="订单列表">
        <div class="board-head">
          <span class="col-no">订单号</span>
          <span class="col-who">收货人</span>
          <span class="col-amount">金额</span>
          <span class="col-status">状态</span>
          <span class="col-time">下单时间</span>
          <span class="col-ops">操作</span>
        </div>

        <div v-if="loading" class="skeleton-rows">
          <div v-for="i in 6" :key="i" class="skeleton-row"></div>
        </div>

        <article v-for="(o, i) in list" v-else :key="o.id" class="row" :style="{ '--i': i }">
          <div class="cell-no">
            <span class="no">{{ o.number }}</span>
            <span class="no-sub">#{{ o.id }}</span>
          </div>
          <div class="cell-who">
            <span class="who-name">{{ o.consignee }}</span>
            <span class="who-phone">{{ o.phone }}</span>
          </div>
          <div class="cell-amount"><i>¥</i>{{ money(o.amount) }}</div>
          <div class="cell-status">
            <span class="st" :class="'st-' + o.status">{{ statusText(o.status) }}</span>
          </div>
          <div class="cell-time">{{ timeText(o.orderTime) }}</div>
          <div class="cell-ops">
            <button type="button" class="op" @click="openDetail(o)">详情</button>
          </div>
        </article>

        <div v-if="!loading && !list.length" class="empty">
          <p class="empty-title">没有符合条件的订单</p>
          <p class="empty-sub">换个状态或清空搜索词试试</p>
        </div>

        <footer v-if="pages > 1" class="pager">
          <button class="pg" type="button" :disabled="page <= 1" @click="go(page - 1)">上一页</button>
          <span class="pg-info">第 <strong class="tnum">{{ page }}</strong> / {{ pages }} 页</span>
          <button class="pg" type="button" :disabled="page >= pages" @click="go(page + 1)">下一页</button>
        </footer>
      </section>

      <p class="foot-note">
        后台只读——退款、接单这些动作必须走商家端，避免多出一条绕过状态机的路径。
      </p>
    </div>

    <!-- 详情抽屉 -->
    <transition name="fade">
      <div v-if="detailVisible" class="mask" @click="closeDetail"></div>
    </transition>
    <aside class="drawer" :class="{ 'is-open': detailVisible }" aria-label="订单详情">
      <header class="drawer-head">
        <div>
          <p class="eyebrow">订单详情</p>
          <h2>{{ detail.order ? detail.order.number : '加载中…' }}</h2>
        </div>
        <button type="button" class="icon-close" aria-label="关闭" @click="closeDetail">×</button>
      </header>

      <div v-if="detail.order" class="drawer-body">
        <div class="d-status">
          <span class="st" :class="'st-' + detail.order.status">{{ detail.statusText }}</span>
          <span class="d-amount"><i>¥</i>{{ money(detail.order.amount) }}</span>
        </div>

        <section class="d-block">
          <h4>收货信息</h4>
          <p class="d-line">{{ detail.order.consignee }} · {{ detail.order.phone }}</p>
          <p class="d-line is-soft">{{ detail.order.address }}</p>
          <p v-if="detail.order.remark" class="d-line is-soft">备注：{{ detail.order.remark }}</p>
        </section>

        <section class="d-block">
          <h4>商品明细</h4>
          <div v-for="d in detail.details" :key="d.id" class="d-item">
            <span class="d-item-name">
              {{ d.name }}
              <em v-if="d.flavor">{{ d.flavor }}</em>
            </span>
            <span class="d-item-num">×{{ d.number }}</span>
            <span class="d-item-amount">¥{{ money(d.amount) }}</span>
          </div>
        </section>

        <section class="d-block">
          <h4>时间线</h4>
          <ul class="timeline">
            <li v-for="t in timeline" :key="t.label" class="tl-item">
              <span class="tl-dot"></span>
              <span class="tl-label">{{ t.label }}</span>
              <span class="tl-time">{{ t.time || '—' }}</span>
            </li>
          </ul>
          <p v-if="detail.order.cancelReason" class="d-line is-warn">取消原因：{{ detail.order.cancelReason }}</p>
        </section>
      </div>
    </aside>
  </AppShell>
</template>

<script>
import AppShell from '../components/AppShell.vue'
import { money } from '../utils/format'
import { listAllOrders, adminOrderDetail } from '../api/admin'

export default {
  name: 'AdminOrders',
  components: { AppShell },
  data () {
    return {
      list: [],
      statusCounts: [],
      status: null,
      keyword: '',
      page: 1,
      size: 15,
      total: 0,
      pages: 0,
      loading: true,
      detailVisible: false,
      detail: { order: null, details: [], statusText: '' }
    }
  },
  computed: {
    sumCount () {
      return this.statusCounts.reduce((acc, s) => acc + s.count, 0)
    },
    timeline () {
      const o = this.detail.order
      if (!o) return []
      return [
        { label: '下单', time: this.timeText(o.orderTime) },
        { label: '支付', time: this.timeText(o.checkoutTime) },
        { label: '派送', time: this.timeText(o.deliveryTime) },
        { label: '完成', time: this.timeText(o.completeTime) },
        { label: '取消/退款', time: this.timeText(o.cancelTime) }
      ]
    }
  },
  created () {
    this.load()
  },
  methods: {
    money,

    async load () {
      this.loading = true
      try {
        const data = await listAllOrders({
          status: this.status === null ? undefined : this.status,
          keyword: this.keyword || undefined,
          page: this.page,
          size: this.size
        })
        this.list = data.list || []
        this.total = data.total || 0
        this.pages = data.pages || 0
        this.statusCounts = data.statusCounts || []
      } catch (e) {
        // 请求层已提示
      } finally {
        this.loading = false
      }
    },

    reload () {
      this.page = 1
      this.load()
    },

    pickStatus (status) {
      if (this.status === status) return
      this.status = status
      this.reload()
    },

    go (p) {
      if (p < 1 || p > this.pages) return
      this.page = p
      this.load()
    },

    async openDetail (order) {
      this.detailVisible = true
      this.detail = { order: null, details: [], statusText: '' }
      try {
        this.detail = await adminOrderDetail(order.id)
      } catch (e) {
        this.detailVisible = false
      }
    },

    closeDetail () {
      this.detailVisible = false
    },

    statusText (status) {
      const found = this.statusCounts.find(s => s.status === status)
      return found ? found.statusText : '未知'
    },

    timeText (value) {
      if (!value) return '—'
      return String(value).replace('T', ' ').slice(0, 16)
    }
  }
}
</script>

<style scoped>
.page {
  max-width: 1320px;
  margin: 0 auto;
  padding: var(--space-6);
}

/* 控制带 */
.hero {
  position: relative;
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: var(--space-6);
  padding: var(--space-6);
  border-radius: var(--r-lg);
  background: linear-gradient(180deg, #1c1712 0%, var(--ink-900) 62%, #100d0a 100%);
  color: #f4efe8;
  box-shadow: var(--sh-lg);
  overflow: hidden;
  isolation: isolate;
}

.aura {
  position: absolute;
  right: -16%;
  bottom: -70%;
  width: 56%;
  aspect-ratio: 1;
  border-radius: 50%;
  background: radial-gradient(circle at 50% 50%, rgba(200, 69, 43, 0.34), transparent 66%);
  filter: blur(40px);
  z-index: -1;
  pointer-events: none;
}

.eyebrow {
  font-size: var(--fs-micro);
  letter-spacing: 0.14em;
  text-transform: uppercase;
  color: rgba(246, 241, 233, 0.4);
}

.hero-num-row {
  display: flex;
  align-items: baseline;
  gap: var(--space-3);
  margin-top: 10px;
}

.hero-num {
  font-family: var(--font-serif);
  font-size: clamp(44px, 5vw, 62px);
  line-height: 0.92;
  letter-spacing: -0.03em;
  color: #fff;
  font-variant-numeric: tabular-nums;
}

.hero-num-side {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.hero-unit {
  font-size: 13px;
  color: rgba(246, 241, 233, 0.62);
}

.hero-sub {
  font-size: 11.5px;
  color: rgba(246, 241, 233, 0.34);
}

.hero-sub .dot {
  margin: 0 6px;
}

.hero-actions {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.search {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  height: 36px;
  padding: 0 10px;
  border-radius: var(--r-full);
  background: rgba(246, 241, 233, 0.08);
  box-shadow: inset 0 0 0 1px rgba(246, 241, 233, 0.12);
  color: rgba(246, 241, 233, 0.5);
}

.search input {
  width: 188px;
  border: 0;
  background: transparent;
  color: #f6f1e9;
  font-size: 12.5px;
  outline: none;
}

.search input::placeholder {
  color: rgba(246, 241, 233, 0.36);
}

.btn-ghost {
  height: 36px;
  padding: 0 15px;
  border-radius: var(--r-full);
  background: rgba(246, 241, 233, 0.1);
  box-shadow: inset 0 0 0 1px rgba(246, 241, 233, 0.14);
  color: #f4efe8;
  font-size: 12.5px;
}

.btn-ghost:disabled {
  opacity: 0.6;
}

/* 分布 */
.dist {
  display: grid;
  grid-template-columns: repeat(8, minmax(0, 1fr));
  gap: var(--space-2);
  margin-top: var(--space-4);
}

.dist-item {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 10px 12px;
  border-radius: var(--r-md);
  background: var(--card);
  box-shadow: inset 0 0 0 1px var(--line-soft);
  text-align: left;
  transition: box-shadow var(--dur-1) var(--ease-out-quart), transform var(--dur-1) var(--ease-out-quart);
}

.dist-item:hover {
  transform: translateY(-1px);
  box-shadow: inset 0 0 0 1px var(--line), var(--sh-sm);
}

.dist-item.is-active {
  background: var(--ember-050);
  box-shadow: inset 0 0 0 1px var(--ember-400);
}

.dist-item.is-zero {
  opacity: 0.55;
}

.dist-label {
  font-size: 10.5px;
  color: var(--ink-400);
}

.dist-num {
  font-family: var(--font-serif);
  font-size: 19px;
  color: var(--ink-900);
}

.dist-item.is-active .dist-num {
  color: var(--ember-700);
}

/* 表格 */
.board {
  margin-top: var(--space-4);
  background: var(--card);
  border-radius: var(--r-lg);
  box-shadow: var(--sh-sm), inset 0 0 0 1px var(--line-soft);
  overflow: hidden;
}

.board-head,
.row {
  display: grid;
  grid-template-columns: minmax(0, 1.5fr) minmax(0, 1fr) 96px 88px minmax(0, 1fr) 64px;
  align-items: center;
  gap: var(--space-3);
  padding: 0 var(--space-4);
}

.board-head {
  height: 38px;
  font-size: 10.5px;
  letter-spacing: 0.1em;
  text-transform: uppercase;
  color: var(--ink-400);
  background: var(--surface-2);
  border-bottom: 1px solid var(--line-soft);
}

.row {
  min-height: 58px;
  border-bottom: 1px solid var(--line-soft);
  animation: row-in var(--duration-slow) var(--ease-smooth-out) both;
  animation-delay: calc(var(--i) * 22ms);
}

.row:last-child {
  border-bottom: 0;
}

.row:hover {
  background: rgba(250, 247, 242, 0.7);
}

@keyframes row-in {
  from { opacity: 0; transform: translateY(4px); }
  to { opacity: 1; transform: translateY(0); }
}

.cell-no {
  display: flex;
  flex-direction: column;
  gap: 1px;
  min-width: 0;
}

.no {
  font-size: 12.5px;
  color: var(--ink-800);
  font-family: var(--font-mono, ui-monospace, monospace);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.no-sub {
  font-size: 10px;
  color: var(--ink-300);
}

.cell-who {
  display: flex;
  flex-direction: column;
  gap: 1px;
  min-width: 0;
}

.who-name {
  font-size: 12.5px;
  color: var(--ink-800);
}

.who-phone {
  font-size: 10.5px;
  color: var(--ink-400);
  font-variant-numeric: tabular-nums;
}

.cell-amount {
  font-family: var(--font-serif);
  font-size: 15px;
  color: var(--ink-900);
  font-variant-numeric: tabular-nums;
}

.cell-amount i {
  font-style: normal;
  font-size: 11px;
  color: var(--ink-400);
  margin-right: 1px;
}

.st {
  display: inline-block;
  padding: 2px 9px;
  border-radius: var(--r-full);
  font-size: 11px;
  background: var(--surface-2);
  color: var(--ink-500);
}

.st-1 { background: rgba(245, 197, 107, 0.18); color: #8a5c14; }
.st-2 { background: var(--ember-050); color: var(--ember-700); }
.st-3 { background: rgba(200, 69, 43, 0.14); color: var(--ember-700); }
.st-4 { background: rgba(30, 122, 90, 0.12); color: var(--ok-700); }
.st-5 { background: rgba(30, 122, 90, 0.16); color: var(--ok-700); }
.st-6,
.st-7 { background: var(--surface-2); color: var(--ink-400); }

.cell-time {
  font-size: 11.5px;
  color: var(--ink-500);
  font-variant-numeric: tabular-nums;
}

.cell-ops {
  text-align: right;
}

.op {
  height: 28px;
  padding: 0 10px;
  border-radius: var(--r-sm);
  font-size: 12px;
  color: var(--ink-600);
}

.op:hover {
  background: var(--surface-2);
  color: var(--ink-900);
}

.empty {
  padding: var(--space-7) var(--space-4);
  text-align: center;
}

.empty-title {
  font-size: 13.5px;
  font-weight: 600;
  color: var(--ink-700);
}

.empty-sub {
  margin-top: 6px;
  font-size: 11.5px;
  color: var(--ink-400);
}

.pager {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: var(--space-3);
  padding: var(--space-3);
  border-top: 1px solid var(--line-soft);
  background: var(--surface);
}

.pg {
  height: 30px;
  padding: 0 14px;
  border-radius: var(--r-full);
  box-shadow: inset 0 0 0 1px var(--line);
  font-size: 12px;
  color: var(--ink-600);
}

.pg:disabled {
  opacity: 0.45;
}

.pg-info {
  font-size: 11.5px;
  color: var(--ink-400);
}

.skeleton-rows {
  padding: var(--space-2) 0;
}

.skeleton-row {
  height: 40px;
  margin: 10px var(--space-4);
  border-radius: var(--r-sm);
  background: linear-gradient(90deg, var(--surface-2) 25%, rgba(240, 232, 220, 0.4) 37%, var(--surface-2) 63%);
  background-size: 400% 100%;
  animation: shimmer 1.4s ease-in-out infinite;
}

@keyframes shimmer {
  from { background-position: 100% 0; }
  to { background-position: 0 0; }
}

.foot-note {
  margin-top: var(--space-4);
  font-size: 11px;
  color: var(--ink-400);
  text-align: center;
}

/* 抽屉 */
.mask {
  position: fixed;
  inset: 0;
  background: rgba(20, 17, 14, 0.42);
  backdrop-filter: blur(2px);
  z-index: var(--z-backdrop);
}

.drawer {
  position: fixed;
  top: 0;
  right: 0;
  bottom: 0;
  width: min(460px, 100vw);
  display: flex;
  flex-direction: column;
  background: var(--card);
  box-shadow: -18px 0 48px -24px rgba(20, 17, 14, 0.5);
  z-index: var(--z-drawer);
  transform: translateX(100%);
  transition: transform var(--duration-very-slow) var(--ease-smooth-out);
}

.drawer.is-open {
  transform: translateX(0);
}

.drawer-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-3);
  padding: var(--space-5) var(--space-5) var(--space-3);
  border-bottom: 1px solid var(--line-soft);
}

.drawer-head .eyebrow {
  color: var(--ember-600);
}

.drawer-head h2 {
  margin-top: 4px;
  font-size: 15px;
  font-family: var(--font-mono, ui-monospace, monospace);
  color: var(--ink-900);
}

.icon-close {
  flex: none;
  width: 30px;
  height: 30px;
  border-radius: var(--r-sm);
  font-size: 19px;
  line-height: 1;
  color: var(--ink-400);
}

.icon-close:hover {
  background: var(--surface-2);
}

.drawer-body {
  flex: 1;
  overflow-y: auto;
  padding: var(--space-4) var(--space-5) var(--space-6);
}

.drawer-body > * {
  flex: none;
}

.d-status {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding-bottom: var(--space-3);
  border-bottom: 1px dashed var(--line);
}

.d-amount {
  font-family: var(--font-serif);
  font-size: 22px;
  color: var(--ink-900);
}

.d-amount i {
  font-style: normal;
  font-size: 12px;
  color: var(--ink-400);
  margin-right: 2px;
}

.d-block {
  margin-top: var(--space-4);
}

.d-block h4 {
  font-size: 11px;
  letter-spacing: 0.1em;
  text-transform: uppercase;
  color: var(--ink-400);
  margin-bottom: var(--space-2);
}

.d-line {
  font-size: 12.5px;
  line-height: 1.7;
  color: var(--ink-700);
}

.d-line.is-soft {
  color: var(--ink-500);
}

.d-line.is-warn {
  margin-top: var(--space-2);
  color: var(--ember-700);
}

.d-item {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 40px 68px;
  gap: 8px;
  align-items: baseline;
  padding: 7px 0;
  border-bottom: 1px solid var(--line-soft);
  font-size: 12.5px;
}

.d-item-name {
  color: var(--ink-800);
  overflow: hidden;
  text-overflow: ellipsis;
}

.d-item-name em {
  font-style: normal;
  margin-left: 6px;
  font-size: 10.5px;
  color: var(--ember-600);
}

.d-item-num {
  color: var(--ink-500);
  text-align: right;
  font-variant-numeric: tabular-nums;
}

.d-item-amount {
  text-align: right;
  color: var(--ink-700);
  font-variant-numeric: tabular-nums;
}

.timeline {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.tl-item {
  display: grid;
  grid-template-columns: 12px 72px minmax(0, 1fr);
  align-items: center;
  gap: 8px;
  font-size: 12px;
}

.tl-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--line-strong);
  justify-self: center;
}

.tl-label {
  color: var(--ink-500);
}

.tl-time {
  color: var(--ink-700);
  font-variant-numeric: tabular-nums;
}

.fade-enter-active,
.fade-leave-active {
  transition: opacity var(--dur-2) var(--ease-out-quart);
}

.fade-enter,
.fade-leave-to {
  opacity: 0;
}

/* 窄屏 */
@media (max-width: 1180px) {
  .dist {
    grid-template-columns: repeat(4, minmax(0, 1fr));
  }
}

@media (max-width: 1040px) {
  .board-head {
    display: none;
  }

  .row {
    display: grid;
    grid-template-columns: minmax(0, 1fr) auto;
    gap: 6px 12px;
    padding: var(--space-3) var(--space-4);
  }

  .cell-no { grid-column: 1; }
  .cell-amount { grid-column: 2; justify-self: end; }
  .cell-who { grid-column: 1; }
  .cell-status { grid-column: 2; justify-self: end; }
  .cell-time { grid-column: 1 / -1; }
  .cell-ops { grid-column: 1 / -1; text-align: right; }
}

@media (max-width: 640px) {
  .page {
    padding: var(--space-4);
  }

  .hero {
    flex-direction: column;
    align-items: stretch;
    gap: var(--space-4);
  }

  .search input {
    width: 100%;
  }

  .search {
    flex: 1;
  }

  .dist {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }

  .drawer {
    width: 100vw;
  }
}
</style>
