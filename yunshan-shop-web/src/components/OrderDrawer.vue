<template>
  <div class="drawer-root" :class="{ 'is-open': visible }">
    <transition name="fade">
      <div v-if="visible" class="backdrop" @click.self="$emit('close')"></div>
    </transition>

    <transition name="slide">
      <aside
        v-if="visible"
        class="panel"
        role="dialog"
        aria-modal="true"
        aria-label="订单详情"
        tabindex="-1"
        ref="panel"
      >
        <header class="panel-head">
          <div class="head-main">
            <p class="eyebrow">订单详情</p>
            <h2 class="number mono">{{ order.number || '—' }}</h2>
          </div>
          <div class="head-side">
            <StatusPill :status="order.status" />
            <button class="icon-btn" aria-label="关闭详情" @click="$emit('close')">
              <svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor"
                   stroke-width="1.8" stroke-linecap="round">
                <path d="M6 6l12 12M18 6L6 18" />
              </svg>
            </button>
          </div>
        </header>

        <div class="panel-body">
          <!-- 金额：第一眼要看到的数 -->
          <section class="amount-block">
            <div>
              <p class="caption">应收金额</p>
              <p class="amount tnum serif">¥{{ money(order.amount) }}</p>
            </div>
            <div class="amount-meta">
              <span>{{ items.length }} 个条目</span>
              <span class="sep"></span>
              <span>{{ payMethodText }}</span>
            </div>
          </section>

          <!-- 收货信息 -->
          <section class="block">
            <h3 class="block-title">收货信息</h3>
            <div class="kv">
              <span class="k">收货人</span>
              <span class="v">{{ order.consignee || '—' }} · {{ order.phone || '—' }}</span>
            </div>
            <div class="kv">
              <span class="k">地址</span>
              <span class="v">{{ order.address || '—' }}</span>
            </div>
            <div class="kv">
              <span class="k">备注</span>
              <span class="v" :class="{ muted: !order.remark }">{{ order.remark || '无' }}</span>
            </div>
          </section>

          <!-- 时间线 -->
          <section class="block">
            <h3 class="block-title">流转记录</h3>
            <ol class="timeline">
              <li v-for="(step, index) in timeline" :key="step.label" class="step" :class="step.state">
                <span class="node" aria-hidden="true"></span>
                <div class="step-main">
                  <span class="step-label">{{ step.label }}</span>
                  <span class="step-time tnum">{{ step.time ? timeFull(step.time) : '—' }}</span>
                </div>
                <p v-if="step.reason" class="step-reason">{{ step.reason }}</p>
                <span v-if="index === 0" class="step-anchor" aria-hidden="true"></span>
              </li>
            </ol>
          </section>

          <!-- 明细 -->
          <section class="block">
            <h3 class="block-title">菜品明细</h3>
            <ul class="items">
              <li v-for="(item, index) in items" :key="index" class="item">
                <div class="item-main">
                  <span class="item-name">{{ item.name }}</span>
                  <span v-if="item.flavor" class="item-flavor">{{ item.flavor }}</span>
                </div>
                <span class="item-qty tnum">×{{ item.number }}</span>
                <span class="item-amount tnum">¥{{ money(item.amount) }}</span>
              </li>
            </ul>
          </section>
        </div>

        <footer v-if="actions.length" class="panel-foot">
          <button
            v-for="action in actions"
            :key="action.key"
            class="btn"
            :class="action.class"
            :disabled="acting"
            @click="$emit('action', action.key)"
          >
            <span v-if="acting && action.primary" class="spinner" aria-hidden="true"></span>
            {{ action.label }}
          </button>
        </footer>
      </aside>
    </transition>
  </div>
</template>

<script>
import StatusPill from './StatusPill.vue'
import { money, timeFull } from '../utils/format'

const ACTION_SETS = {
  2: [
    { key: 'reject', label: '拒单退款', class: 'btn-danger' },
    { key: 'accept', label: '接单', class: 'btn-primary', primary: true }
  ],
  3: [{ key: 'deliver', label: '开始派送', class: 'btn-primary', primary: true }],
  4: [{ key: 'complete', label: '确认完成', class: 'btn-primary', primary: true }]
}

export default {
  name: 'OrderDrawer',
  components: { StatusPill },
  props: {
    visible: { type: Boolean, default: false },
    order: { type: Object, default: () => ({}) },
    items: { type: Array, default: () => [] },
    acting: { type: Boolean, default: false }
  },
  computed: {
    actions () {
      return ACTION_SETS[Number(this.order.status)] || []
    },
    payMethodText () {
      const method = Number(this.order.payMethod)
      if (method === 1) return '模拟微信支付'
      if (method === 2) return '模拟余额支付'
      return '未支付'
    },
    timeline () {
      const order = this.order
      if (!order || !order.id) return []
      const steps = [
        { label: '已下单', time: order.orderTime, state: 'done' },
        { label: '已支付', time: order.checkoutTime, state: 'done' },
        { label: '开始派送', time: order.deliveryTime, state: 'done' },
        { label: '已完成', time: order.completeTime, state: 'done' }
      ]

      if (Number(order.status) === 6) {
        steps.push({
          label: '已取消',
          time: order.cancelTime,
          state: 'terminal danger',
          reason: order.cancelReason
        })
      } else if (Number(order.status) === 7) {
        steps.push({
          label: '已退款',
          time: order.cancelTime,
          state: 'terminal danger',
          reason: order.cancelReason
        })
      }

      const lastDone = steps.reduce((acc, step, index) => (step.time ? index : acc), -1)
      return steps.map((step, index) => ({
        ...step,
        state: step.time ? (step.state === 'done' ? 'done' : step.state) : (index === lastDone + 1 ? 'current' : 'todo')
      }))
    }
  },
  watch: {
    visible (open) {
      if (open) {
        this.$nextTick(() => {
          if (this.$refs.panel) this.$refs.panel.focus()
        })
        document.addEventListener('keydown', this.onKey)
      } else {
        document.removeEventListener('keydown', this.onKey)
      }
    }
  },
  beforeDestroy () {
    document.removeEventListener('keydown', this.onKey)
  },
  methods: {
    money,
    timeFull,
    onKey (event) {
      if (event.key === 'Escape') this.$emit('close')
    }
  }
}
</script>

<style scoped>
.drawer-root {
  position: relative;
  z-index: var(--z-drawer);
}

.backdrop {
  position: fixed;
  inset: 0;
  background: rgba(20, 17, 14, 0.34);
}

.panel {
  position: fixed;
  top: 0;
  right: 0;
  bottom: 0;
  width: min(480px, 100vw);
  display: flex;
  flex-direction: column;
  background: var(--paper);
  box-shadow: var(--sh-lg);
  outline: none;
}

/* ---------------- 头部 ---------------- */
.panel-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-3);
  padding: var(--space-5) var(--space-5) var(--space-4);
  background: var(--surface);
  border-bottom: 1px solid var(--line);
}

.eyebrow {
  font-size: 11px;
  letter-spacing: 0.14em;
  text-transform: uppercase;
  color: var(--ink-400);
}

.number {
  margin-top: 4px;
  font-size: 17px;
  font-weight: 600;
  color: var(--ink-900);
}

.head-side {
  display: flex;
  align-items: center;
  gap: 8px;
}

.icon-btn {
  width: 32px;
  height: 32px;
  border-radius: var(--r-sm);
  display: grid;
  place-items: center;
  color: var(--ink-400);
  transition: background-color var(--dur-1) var(--ease-out-quart), color var(--dur-1) var(--ease-out-quart);
}

.icon-btn:hover {
  background: var(--neutral-050);
  color: var(--ink-800);
}

/* ---------------- 主体 ---------------- */
.panel-body {
  flex: 1;
  overflow-y: auto;
  padding: var(--space-5);
  display: flex;
  flex-direction: column;
  gap: var(--space-5);
}

.amount-block {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: var(--space-4);
  padding-bottom: var(--space-4);
  border-bottom: 1px dashed var(--line-strong);
}

.caption {
  font-size: 11.5px;
  letter-spacing: 0.08em;
  color: var(--ink-400);
}

.amount {
  margin-top: 2px;
  font-size: 32px;
  line-height: 1.1;
  font-weight: 600;
  letter-spacing: -0.02em;
  color: var(--ink-900);
}

.amount-meta {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  color: var(--ink-400);
  padding-bottom: 4px;
}

.sep {
  width: 1px;
  height: 11px;
  background: var(--line-strong);
}

.block-title {
  font-size: 12px;
  font-weight: 650;
  letter-spacing: 0.08em;
  color: var(--ink-400);
  text-transform: uppercase;
  margin-bottom: var(--space-3);
}

.kv {
  display: grid;
  grid-template-columns: 60px 1fr;
  gap: var(--space-3);
  padding: 5px 0;
  font-size: 13px;
}

.k {
  color: var(--ink-400);
}

.v {
  color: var(--ink-800);
}

.v.muted {
  color: var(--ink-300);
}

/* ---------------- 时间线 ---------------- */
.timeline {
  list-style: none;
  margin: 0;
  padding: 0;
}

.step {
  position: relative;
  display: grid;
  grid-template-columns: 18px 1fr;
  gap: 10px;
  padding-bottom: var(--space-3);
}

.step:not(:last-child)::after {
  content: '';
  position: absolute;
  left: 4.5px;
  top: 14px;
  bottom: 0;
  width: 1px;
  background: var(--line);
}

.node {
  width: 10px;
  height: 10px;
  margin-top: 4px;
  margin-left: 0;
  border-radius: var(--r-full);
  background: var(--surface);
  box-shadow: inset 0 0 0 1.5px var(--line-strong);
}

.step.done .node {
  background: var(--ink-800);
  box-shadow: inset 0 0 0 1.5px var(--ink-800);
}

.step.current .node {
  background: var(--ember-500);
  box-shadow: 0 0 0 4px var(--ember-100);
}

.step.terminal .node {
  background: var(--danger-600);
  box-shadow: inset 0 0 0 1.5px var(--danger-600);
}

.step-main {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--space-3);
}

.step-label {
  font-size: 13px;
  color: var(--ink-700);
}

.step.todo .step-label {
  color: var(--ink-300);
}

.step-time {
  font-size: 12px;
  color: var(--ink-400);
}

.step-reason {
  grid-column: 2;
  margin-top: 2px;
  font-size: 12px;
  color: var(--danger-700);
}

/* ---------------- 明细 ---------------- */
.items {
  list-style: none;
  margin: 0;
  padding: 0;
  border: 1px solid var(--line);
  border-radius: var(--r-md);
  background: var(--surface);
  overflow: hidden;
}

.item {
  display: grid;
  grid-template-columns: 1fr auto auto;
  align-items: center;
  gap: var(--space-3);
  padding: 10px var(--space-3);
}

.item + .item {
  border-top: 1px solid var(--line-soft);
}

.item-main {
  display: flex;
  align-items: baseline;
  gap: 8px;
  min-width: 0;
}

.item-name {
  font-size: 13.5px;
  color: var(--ink-800);
}

.item-flavor {
  font-size: 11.5px;
  color: var(--ink-400);
  background: var(--surface-2);
  border-radius: var(--r-full);
  padding: 1px 7px;
}

.item-qty {
  font-size: 12.5px;
  color: var(--ink-400);
}

.item-amount {
  font-size: 13px;
  font-weight: 600;
  color: var(--ink-800);
  min-width: 66px;
  text-align: right;
}

/* ---------------- 底部操作 ---------------- */
.panel-foot {
  display: flex;
  justify-content: flex-end;
  gap: var(--space-3);
  padding: var(--space-4) var(--space-5) calc(var(--space-4) + env(safe-area-inset-bottom));
  background: var(--surface);
  border-top: 1px solid var(--line);
}

.spinner {
  width: 13px;
  height: 13px;
  border-radius: var(--r-full);
  border: 2px solid rgba(255, 255, 255, 0.45);
  border-top-color: #fff;
  animation: spin 0.7s linear infinite;
}

@keyframes spin {
  to { transform: rotate(360deg); }
}

/* ---------------- 过渡 ---------------- */
.fade-enter-active,
.fade-leave-active {
  transition: opacity var(--dur-2) var(--ease-out-quart);
}

.fade-enter,
.fade-leave-to {
  opacity: 0;
}

.slide-enter-active {
  transition: transform var(--dur-3) var(--ease-out-expo);
}

.slide-leave-active {
  transition: transform var(--dur-2) var(--ease-in-quad);
}

.slide-enter,
.slide-leave-to {
  transform: translateX(100%);
}

@media (max-width: 640px) {
  .panel {
    width: 100vw;
  }

  .panel-body {
    padding: var(--space-4);
  }

  .amount {
    font-size: 28px;
  }
}
</style>
