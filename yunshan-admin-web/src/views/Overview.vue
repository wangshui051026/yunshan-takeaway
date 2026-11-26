<template>
  <AppShell active="overview">
    <div class="page">
      <!-- 深色数据带：标题、控件与四个指标在同一个锚点上 -->
      <header class="hero">
        <span class="hero-glow" aria-hidden="true"></span>
        <span class="hero-lines" aria-hidden="true"></span>

        <div class="hero-head">
          <div class="hero-lead">
            <p class="hero-eyebrow">运营总览</p>
            <h1>今天的店，跑得怎么样</h1>
            <p class="hero-meta">{{ today }}　·　更新于 {{ updatedAt }}</p>
          </div>

          <div class="hero-actions">
            <button
              class="toggle"
              :class="{ 'is-on': autoRefresh }"
              :aria-pressed="String(autoRefresh)"
              @click="toggleAuto"
            >
              <span class="toggle-dot" aria-hidden="true"></span>
              自动刷新 30s
            </button>
            <button class="btn hero-btn btn-sm" type="button" :disabled="loading" @click="load(true)">
              {{ loading ? '刷新中' : '立即刷新' }}
            </button>
          </div>
        </div>

        <dl v-if="data" class="metrics">
          <div v-for="card in kpis" :key="card.key" class="metric">
            <dt class="metric-label">
              {{ card.label }}
              <span v-if="card.badge" class="metric-badge">{{ card.badge }}</span>
            </dt>
            <dd class="metric-value tnum" :class="card.tone">
              <span v-if="card.prefix" class="metric-cur">{{ card.prefix }}</span>{{ card.value }}
            </dd>
            <p class="metric-foot">{{ card.foot }}</p>
          </div>
        </dl>
        <div v-else class="metrics metrics-sk" aria-hidden="true">
          <div v-for="n in 4" :key="n" class="metric">
            <div class="sk sk-label"></div>
            <div class="sk sk-value"></div>
            <div class="sk sk-foot"></div>
          </div>
        </div>
      </header>

      <template v-if="data">
        <!-- 趋势 + 状态分布 -->
        <section class="grid-2">
          <article class="card rise" style="--i: 3">
            <header class="card-head">
              <h2>近 7 日订单</h2>
              <p class="card-note">共 {{ trendTotal.orders }} 单 · 成交 ¥{{ trendTotal.amount }}</p>
            </header>

            <div class="chart" role="img" :aria-label="trendAria">
              <svg :viewBox="'0 0 ' + chart.w + ' ' + chart.h" preserveAspectRatio="xMidYMid meet">
                <g class="grid">
                  <line
                    v-for="line in chart.guides"
                    :key="line.y"
                    :x1="chart.padL"
                    :x2="chart.w - chart.padR"
                    :y1="line.y"
                    :y2="line.y"
                  />
                  <text
                    v-for="line in chart.guides"
                    :key="'t' + line.y"
                    :x="chart.padL - 8"
                    :y="line.y + 4"
                    text-anchor="end"
                    class="axis-text axis-text-y"
                  >{{ line.label }}</text>
                </g>

                <g v-for="bar in chart.bars" :key="bar.date">
                  <rect
                    :x="bar.x"
                    :y="bar.y"
                    :width="bar.w"
                    :height="bar.h"
                    rx="3"
                    :class="bar.active ? 'bar is-today' : 'bar'"
                    :style="{ animationDelay: bar.delay }"
                  >
                    <title>{{ bar.label }}</title>
                  </rect>
                  <text
                    v-if="bar.value > 0"
                    :x="bar.cx"
                    :y="bar.y - 6"
                    text-anchor="middle"
                    class="bar-value"
                    :style="{ animationDelay: bar.delay }"
                  >{{ bar.value }}</text>
                  <text
                    :x="bar.cx"
                    :y="chart.h - 8"
                    text-anchor="middle"
                    :class="bar.active ? 'axis-text is-today' : 'axis-text'"
                  >{{ bar.tick }}</text>
                </g>
              </svg>
            </div>
          </article>

          <article class="card rise" style="--i: 4">
            <header class="card-head">
              <h2>订单状态分布</h2>
              <p class="card-note">累计 {{ summary.totalOrders }} 单</p>
            </header>

            <ul class="status-list">
              <li
                v-for="(slice, i) in statuses"
                :key="slice.status"
                class="status-row"
                :class="{ 'is-zero': !slice.count }"
                :style="{ '--i': i }"
              >
                <span class="status-name">
                  <span class="status-dot" :class="'tone-' + slice.status" aria-hidden="true"></span>
                  {{ slice.statusText }}
                </span>
                <span class="status-track">
                  <span
                    class="status-fill"
                    :class="'tone-' + slice.status"
                    :style="{ transform: 'scaleX(' + barRatio(slice.count, maxStatus) + ')', transitionDelay: (i * 45) + 'ms' }"
                  ></span>
                </span>
                <span class="status-count tnum">{{ slice.count }}</span>
              </li>
            </ul>
          </article>
        </section>

        <!-- 热销 -->
        <section class="card rise" style="--i: 8">
          <header class="card-head">
            <h2>热销菜品</h2>
            <p class="card-note">按累计份数排序，取前 5</p>
          </header>

          <ol v-if="topDishes.length" class="top-list">
            <li
              v-for="(dish, index) in topDishes"
              :key="dish.name"
              class="top-row"
              :style="{ '--i': index }"
            >
              <span class="rank serif">{{ String(index + 1).padStart(2, '0') }}</span>
              <span class="top-name">{{ dish.name }}</span>
              <span class="top-track">
                <span
                  class="top-fill"
                  :style="{ transform: 'scaleX(' + barRatio(dish.quantity, topDishes[0].quantity) + ')', transitionDelay: (index * 55) + 'ms' }"
                ></span>
              </span>
              <span class="top-qty tnum">{{ dish.quantity }} 份</span>
              <span class="top-amount tnum">¥{{ money(dish.amount) }}</span>
            </li>
          </ol>
          <p v-else class="empty">还没有订单明细，下第一单后这里会出现排行。</p>
        </section>

        <!-- 口径说明 -->
        <footer class="meta">
          <span>{{ summary.totalPaidAmount ? ('累计成交 ¥' + money(summary.totalPaidAmount)) : '累计成交 ¥0.00' }}</span>
          <span class="sep" aria-hidden="true"></span>
          <span>成交额只计「待接单及之后」的订单，待付款与已取消不计入</span>
          <span class="sep" aria-hidden="true"></span>
          <span>聚合服务端缓存 10 秒</span>
        </footer>
      </template>

      <!-- 加载失败 -->
      <div v-else class="card empty-card">
        <p class="empty">没能取到数据。</p>
        <button class="btn btn-ghost btn-sm" type="button" @click="load(true)">重试</button>
      </div>
    </div>
  </AppShell>
</template>

<script>
import AppShell from '../components/AppShell.vue'
import { overview } from '../api/admin'
import { money, moneyCompact, todayLabel, clock } from '../utils/format'

export default {
  name: 'OverviewView',
  components: { AppShell },
  data () {
    return {
      loading: false,
      data: null,
      updatedAt: '—',
      autoRefresh: true,
      timer: null,
      hidden: false
    }
  },
  computed: {
    today () {
      return todayLabel()
    },
    summary () {
      return (this.data && this.data.summary) || {}
    },
    statuses () {
      return (this.data && this.data.statuses) || []
    },
    trend () {
      return (this.data && this.data.trend) || []
    },
    topDishes () {
      return (this.data && this.data.topDishes) || []
    },
    maxStatus () {
      return this.statuses.reduce((max, s) => Math.max(max, s.count), 0) || 1
    },
    kpis () {
      const s = this.summary
      return [
        {
          key: 'todayPaid',
          label: '今日成交额',
          prefix: '¥',
          value: moneyCompact(s.todayPaidAmount),
          foot: '只计已支付及之后',
          tone: 'is-accent'
        },
        {
          key: 'todayOrders',
          label: '今日订单',
          value: s.todayOrders != null ? s.todayOrders : 0,
          foot: '含待付款与已取消',
          tone: ''
        },
        {
          key: 'waiting',
          label: '待接单',
          value: s.waitingAccept != null ? s.waitingAccept : 0,
          foot: s.waitingAccept > 0 ? '商家需要现在处理' : '当前没有积压',
          tone: s.waitingAccept > 0 ? 'is-warn' : '',
          badge: s.waitingAccept > 0 ? '待办' : ''
        },
        {
          key: 'newUsers',
          label: '今日新增顾客',
          value: s.todayNewUsers != null ? s.todayNewUsers : 0,
          foot: '按注册时间统计',
          tone: ''
        }
      ]
    },
    trendTotal () {
      const orders = this.trend.reduce((sum, p) => sum + (p.orderCount || 0), 0)
      const amount = this.trend.reduce((sum, p) => sum + Number(p.paidAmount || 0), 0)
      return { orders, amount: money(amount) }
    },
    trendAria () {
      return '近 7 日订单量：' + this.trend
        .map(p => p.date.slice(5) + ' ' + p.orderCount + ' 单')
        .join('，')
    },
    /** 手算 SVG 柱状图，不引图表库 */
    chart () {
      const w = 620
      const h = 220
      const padL = 34
      const padR = 10
      const padT = 22
      const padB = 30
      const plotW = w - padL - padR
      const plotH = h - padT - padB
      const points = this.trend
      const max = points.reduce((m, p) => Math.max(m, p.orderCount || 0), 0) || 1
      const step = Math.max(1, Math.ceil(max / 4))
      const niceMax = step * 4

      const slot = points.length ? plotW / points.length : plotW
      const barW = Math.min(38, slot * 0.52)
      const todayKey = points.length ? points[points.length - 1].date : ''

      const bars = points.map((p, i) => {
        const value = p.orderCount || 0
        const barH = Math.round((value / niceMax) * plotH)
        const cx = padL + slot * i + slot / 2
        const day = new Date(String(p.date).replace(/-/g, '/'))
        return {
          date: p.date,
          value,
          cx,
          x: cx - barW / 2,
          y: padT + (plotH - barH),
          h: barH,
          w: barW,
          tick: isNaN(day.getTime()) ? String(p.date).slice(5) : (day.getMonth() + 1) + '-' + day.getDate(),
          active: p.date === todayKey,
          // 柱子从左往右依次长出来，比整张图一起淡入更像"数据在到达"
          delay: (i * 45) + 'ms',
          label: p.date + ' · ' + value + ' 单 · ¥' + Number(p.paidAmount || 0).toFixed(2)
        }
      })

      const guides = [0, 1, 2, 3, 4].map(i => ({
        y: padT + plotH - (plotH / 4) * i,
        label: String(Math.round((niceMax / 4) * i))
      }))

      return { w, h, padL, padR, padT, padB, bars, guides }
    }
  },
  mounted () {
    this.load()
    this.startTimer()
    document.addEventListener('visibilitychange', this.onVisibility)
  },
  beforeDestroy () {
    this.stopTimer()
    document.removeEventListener('visibilitychange', this.onVisibility)
  },
  methods: {
    money,
    barRatio (value, max) {
      if (!max) return 0
      return Math.max(value / max, value > 0 ? 0.02 : 0)
    },
    load () {
      if (this.loading) return
      this.loading = true
      overview()
        .then(data => {
          this.data = data || null
          this.updatedAt = clock()
        })
        .catch(() => {})
        .finally(() => {
          this.loading = false
        })
    },
    toggleAuto () {
      this.autoRefresh = !this.autoRefresh
      if (this.autoRefresh) {
        this.startTimer()
      } else {
        this.stopTimer()
      }
    },
    startTimer () {
      this.stopTimer()
      this.timer = setInterval(() => {
        if (this.hidden || this.loading) return
        this.load()
      }, 30000)
    },
    stopTimer () {
      if (this.timer) {
        clearInterval(this.timer)
        this.timer = null
      }
    },
    onVisibility () {
      this.hidden = document.hidden
      if (!this.hidden && this.autoRefresh) {
        this.load()
      }
    }
  }
}
</script>

<style scoped>
.page {
  padding: var(--space-6) var(--space-6) var(--space-7);
  max-width: 1240px;
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}

/* ---------------- 深色数据带 ---------------- */
.hero {
  position: relative;
  padding: var(--space-6);
  border-radius: var(--r-2xl);
  background:
    radial-gradient(120% 150% at 88% 4%, #2b2119 0%, transparent 56%),
    linear-gradient(180deg, #1c1712 0%, var(--ink-900) 58%, #0f0c09 100%);
  color: #f6f1e9;
  overflow: hidden;
  isolation: isolate;
  box-shadow: var(--sh-lg), inset 0 1px 0 rgba(255, 255, 255, 0.06);
  animation: rise-in var(--duration-very-slow) var(--ease-smooth-out) both;
}

.hero-glow {
  position: absolute;
  right: -8%;
  top: -58%;
  width: 54%;
  aspect-ratio: 1;
  border-radius: 50%;
  background: radial-gradient(
    circle at 50% 50%,
    rgba(220, 98, 72, 0.4),
    rgba(200, 69, 43, 0.12) 46%,
    transparent 68%
  );
  filter: blur(26px);
  animation: glow-drift 20s var(--ease-in-out) infinite;
  z-index: -1;
}

.hero-lines {
  position: absolute;
  inset: 0;
  background-image: repeating-linear-gradient(
    115deg,
    rgba(246, 241, 233, 0.05) 0 1px,
    transparent 1px 13px
  );
  -webkit-mask-image: linear-gradient(90deg, rgba(0, 0, 0, 0.8), transparent 70%);
  mask-image: linear-gradient(90deg, rgba(0, 0, 0, 0.8), transparent 70%);
  z-index: -1;
}

.hero-head {
  position: relative;
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-4);
  flex-wrap: wrap;
}

.hero-eyebrow {
  font-size: var(--fs-micro);
  letter-spacing: 0.2em;
  text-transform: uppercase;
  color: rgba(246, 241, 233, 0.42);
}

.hero-lead h1 {
  margin-top: 8px;
  font-size: clamp(20px, 2.4vw, 27px);
  line-height: 1.2;
  letter-spacing: -0.02em;
  color: #fbf7f1;
}

.hero-meta {
  margin-top: 6px;
  font-size: var(--fs-xs);
  color: rgba(246, 241, 233, 0.42);
}

.hero-actions {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  flex: none;
}

.toggle {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  height: 30px;
  padding: 0 12px;
  border-radius: var(--r-full);
  font-size: var(--fs-sm);
  color: rgba(246, 241, 233, 0.55);
  background: rgba(246, 241, 233, 0.06);
  box-shadow: inset 0 0 0 1px rgba(246, 241, 233, 0.14);
  transition:
    color var(--duration-quick) var(--ease-smooth-out),
    background-color var(--duration-quick) var(--ease-smooth-out);
}

.toggle-dot {
  width: 6px;
  height: 6px;
  border-radius: var(--r-full);
  background: rgba(246, 241, 233, 0.3);
  transition: background-color var(--duration-fast) var(--ease-smooth-out);
}

.toggle.is-on {
  color: rgba(246, 241, 233, 0.88);
  background: rgba(246, 241, 233, 0.1);
}

.toggle.is-on .toggle-dot {
  background: #6ee0ac;
  box-shadow: 0 0 0 3px rgba(110, 224, 172, 0.16);
}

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

/* 四个指标在一行，用透明白发丝线分隔，不用卡片 */
.metrics {
  position: relative;
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: var(--space-5);
  margin: var(--space-6) 0 0;
  padding-top: var(--space-5);
  border-top: 1px solid rgba(246, 241, 233, 0.1);
}

.metric {
  min-width: 0;
  padding-left: var(--space-5);
  border-left: 1px solid rgba(246, 241, 233, 0.1);
  animation: digit-pop var(--duration-very-slow) var(--ease-smooth-out) both;
}

.metric:first-child {
  padding-left: 0;
  border-left: 0;
}

.metric:nth-child(1) { animation-delay: 80ms; }
.metric:nth-child(2) { animation-delay: 140ms; }
.metric:nth-child(3) { animation-delay: 200ms; }
.metric:nth-child(4) { animation-delay: 260ms; }

.metric-label {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: var(--fs-xs);
  letter-spacing: 0.06em;
  color: rgba(246, 241, 233, 0.45);
}

.metric-badge {
  padding: 1px 6px;
  border-radius: var(--r-full);
  font-size: 9.5px;
  letter-spacing: 0.06em;
  color: #ffb59e;
  background: rgba(220, 98, 72, 0.18);
  box-shadow: inset 0 0 0 1px rgba(220, 98, 72, 0.3);
}

.metric-value {
  margin-top: 10px;
  font-family: var(--font-serif);
  font-size: clamp(28px, 3vw, 38px);
  line-height: 1;
  font-weight: 600;
  letter-spacing: -0.03em;
  color: #fff;
}

.metric-cur {
  font-size: 0.56em;
  font-weight: 500;
  margin-right: 2px;
  color: rgba(246, 241, 233, 0.5);
}

.metric-value.is-accent {
  color: #ff9d82;
}

.metric-value.is-warn {
  color: #f5c56b;
}

.metric-foot {
  margin-top: 8px;
  font-size: var(--fs-xs);
  color: rgba(246, 241, 233, 0.36);
}

/* 骨架 */
.metrics-sk .sk {
  background: rgba(246, 241, 233, 0.1);
  border-radius: var(--r-sm);
  animation: breathe 1.4s var(--ease-in-out) infinite;
}

.sk-label { width: 56px; height: 11px; }
.sk-value { width: 88px; height: 30px; margin-top: 12px; }
.sk-foot { width: 72px; height: 10px; margin-top: 10px; }

/* ---------------- 卡片 ---------------- */
.grid-2 {
  display: grid;
  grid-template-columns: minmax(0, 1.35fr) minmax(0, 1fr);
  gap: var(--space-3);
}

.card {
  padding: var(--space-5);
  background: var(--card);
  border: 1px solid var(--card-border);
  border-radius: var(--r-lg);
  min-width: 0;
  transition:
    box-shadow var(--duration-fast) var(--ease-smooth-out),
    border-color var(--duration-fast) var(--ease-smooth-out);
}

.card:hover {
  border-color: var(--line);
  box-shadow: var(--sh-sm);
}

.card-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--space-3);
  margin-bottom: var(--space-4);
}

.card-head h2 {
  font-size: var(--fs-sm);
  font-weight: 650;
  letter-spacing: 0.02em;
  color: var(--ink-800);
}

.card-note {
  font-size: var(--fs-xs);
  color: var(--ink-400);
}

/* ---------------- 图表 ---------------- */
.chart {
  width: 100%;
}

.chart svg {
  display: block;
  width: 100%;
  height: auto;
  overflow: visible;
}

.grid line {
  stroke: var(--line-soft);
  stroke-width: 1;
}

.axis-text {
  font-size: 10px;
  fill: var(--ink-300);
}

.axis-text.is-today {
  fill: var(--ember-600);
  font-weight: 600;
}

/* 柱子从底部生长，配合 delay 形成"数据到齐"的节奏 */
@keyframes bar-grow {
  from {
    transform: scaleY(0);
    opacity: 0;
  }
  to {
    transform: scaleY(1);
    opacity: 1;
  }
}

.bar {
  fill: var(--line-strong);
  transform-box: fill-box;
  transform-origin: bottom;
  animation: bar-grow var(--duration-slow) var(--ease-smooth-out) both;
  transition: fill var(--duration-fast) var(--ease-smooth-out);
}

.bar:hover {
  fill: var(--ink-300);
}

.bar.is-today {
  fill: var(--ember-500);
}

.bar.is-today:hover {
  fill: var(--ember-600);
}

@keyframes value-fade {
  from { opacity: 0; }
  to { opacity: 1; }
}

.bar-value {
  font-size: 10.5px;
  fill: var(--ink-600);
  font-variant-numeric: tabular-nums;
  animation: value-fade var(--duration-slow) var(--ease-smooth-out) both;
}

/* ---------------- 状态分布 ---------------- */
.status-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 9px;
}

.status-row {
  display: grid;
  grid-template-columns: 88px minmax(0, 1fr) 40px;
  align-items: center;
  gap: var(--space-3);
  animation: rise-in var(--duration-slow) var(--ease-smooth-out) both;
  animation-delay: calc(var(--i) * 35ms + 120ms);
}

/* 0 单的状态整行降噪，否则空轨道会被误读成"有一截" */
.status-row.is-zero {
  opacity: 0.42;
}

.status-name {
  display: flex;
  align-items: center;
  gap: 7px;
  font-size: var(--fs-sm);
  color: var(--ink-600);
}

.status-dot {
  width: 7px;
  height: 7px;
  border-radius: var(--r-full);
  background: var(--ink-300);
}

.status-track {
  height: 7px;
  border-radius: var(--r-full);
  background: var(--surface-2);
  overflow: hidden;
}

.status-fill {
  display: block;
  height: 100%;
  border-radius: var(--r-full);
  background: var(--ink-300);
  transform-origin: left center;
  transition: transform var(--duration-slow) var(--ease-smooth-out);
}

.status-count {
  text-align: right;
  font-size: var(--fs-sm);
  color: var(--ink-700);
}

.tone-1.status-dot, .tone-1.status-fill { background: var(--warn-600); }
.tone-2.status-dot, .tone-2.status-fill { background: var(--ember-500); }
.tone-3.status-dot, .tone-3.status-fill { background: var(--info-600); }
.tone-4.status-dot, .tone-4.status-fill { background: var(--info-700); }
.tone-5.status-dot, .tone-5.status-fill { background: var(--ok-600); }
.tone-6.status-dot, .tone-6.status-fill { background: var(--ink-300); }
.tone-7.status-dot, .tone-7.status-fill { background: var(--danger-600); }

/* ---------------- 热销 ---------------- */
.top-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.top-row {
  display: grid;
  grid-template-columns: 26px minmax(96px, 148px) minmax(0, 1fr) 56px 78px;
  align-items: center;
  gap: var(--space-3);
  padding: 10px var(--space-2);
  border-radius: var(--r-sm);
  border-bottom: 1px solid var(--line-soft);
  animation: rise-in var(--duration-slow) var(--ease-smooth-out) both;
  animation-delay: calc(var(--i) * 45ms + 160ms);
  transition: background-color var(--duration-quick) var(--ease-smooth-out);
}

.top-row:hover {
  background: var(--surface-2);
}

.top-row:last-child {
  border-bottom: 0;
}

.rank {
  font-size: var(--fs-sm);
  color: var(--ink-300);
}

.top-row:first-child .rank {
  color: var(--ember-500);
}

.top-name {
  font-size: 13px;
  color: var(--ink-800);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.top-track {
  height: 6px;
  border-radius: var(--r-full);
  background: var(--surface-2);
  overflow: hidden;
}

.top-fill {
  display: block;
  height: 100%;
  border-radius: var(--r-full);
  background: linear-gradient(90deg, var(--ember-400), var(--ember-500));
  transform-origin: left center;
  transition: transform var(--duration-slow) var(--ease-smooth-out);
}

.top-qty {
  text-align: right;
  font-size: var(--fs-sm);
  color: var(--ink-600);
}

.top-amount {
  text-align: right;
  font-size: var(--fs-sm);
  color: var(--ink-500);
}

/* ---------------- 说明 / 空态 ---------------- */
.meta {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  font-size: var(--fs-xs);
  color: var(--ink-300);
}

.sep {
  width: 3px;
  height: 3px;
  border-radius: var(--r-full);
  background: currentColor;
}

.empty {
  padding: var(--space-5) 0;
  font-size: var(--fs-sm);
  color: var(--ink-400);
  text-align: center;
}

.empty-card {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: var(--space-3);
}

/* ---------------- 响应式 ---------------- */
@media (max-width: 1180px) {
  .grid-2 {
    grid-template-columns: minmax(0, 1fr);
  }

  .metrics {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: var(--space-4);
    row-gap: var(--space-5);
  }

  /* 换成 2 列后，每行首个元素会带着左侧竖线 → 全部撤掉 */
  .metric {
    padding-left: 0;
    border-left: 0;
  }
}

@media (max-width: 860px) {
  .page {
    padding: var(--space-4) var(--space-4) var(--space-6);
  }

  .hero {
    padding: var(--space-5);
    border-radius: var(--r-xl);
  }

  .hero-glow {
    right: -24%;
    top: -34%;
    width: 84%;
  }

  .hero-head {
    flex-direction: column;
  }

  .card {
    padding: var(--space-4);
  }
}

@media (max-width: 640px) {
  .chart svg .axis-text,
  .chart svg .bar-value {
    font-size: 13px;
  }

  .chart svg .axis-text-y {
    display: none;
  }

  .metrics {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: var(--space-3);
    row-gap: var(--space-4);
  }

  .metric-value {
    font-size: 24px;
  }

  .metric-foot {
    font-size: 10.5px;
  }

  .top-row {
    grid-template-columns: 22px minmax(0, 1fr) 52px;
  }

  .top-track,
  .top-amount {
    display: none;
  }
}
</style>
