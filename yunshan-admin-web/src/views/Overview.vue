<template>
  <AppShell active="overview">
    <div class="page">
      <!-- 页头 -->
      <header class="page-head">
        <div class="head-left">
          <p class="eyebrow">运营总览</p>
          <h1>今天的店，跑得怎么样</h1>
          <p class="sub">{{ today }}　·　数据更新于 {{ updatedAt }}</p>
        </div>

        <div class="head-right">
          <button
            class="toggle"
            type="button"
            :class="{ 'is-on': autoRefresh }"
            :aria-pressed="String(autoRefresh)"
            @click="toggleAuto"
          >
            <span class="toggle-dot" aria-hidden="true"></span>
            自动刷新 30s
          </button>
          <button class="btn btn-ghost btn-sm" type="button" :disabled="loading" @click="load(true)">
            {{ loading ? '刷新中' : '立即刷新' }}
          </button>
        </div>
      </header>

      <!-- 加载骨架 -->
      <div v-if="loading && !data" class="skeleton-wrap" aria-hidden="true">
        <div class="kpis">
          <div v-for="n in 4" :key="n" class="kpi-card sk"></div>
        </div>
        <div class="grid-2">
          <div class="card sk sk-tall"></div>
          <div class="card sk sk-tall"></div>
        </div>
      </div>

      <template v-else-if="data">
        <!-- KPI 四联 -->
        <section class="kpis" aria-label="核心指标">
          <article
            v-for="card in kpis"
            :key="card.key"
            class="kpi-card"
            :class="card.tone"
          >
            <p class="kpi-label">
              {{ card.label }}
              <span v-if="card.hint" class="kpi-hint">{{ card.hint }}</span>
            </p>
            <p class="kpi-value tnum">
              <span v-if="card.prefix" class="kpi-prefix">{{ card.prefix }}</span>{{ card.value }}
            </p>
            <p class="kpi-foot">{{ card.foot }}</p>
          </article>
        </section>

        <!-- 趋势 + 状态分布 -->
        <section class="grid-2">
          <article class="card">
            <header class="card-head">
              <h2>近 7 日订单</h2>
              <p class="card-note">共 {{ trendTotal.orders }} 单 · 成交 ¥{{ trendTotal.amount }}</p>
            </header>

            <div class="chart" role="img" :aria-label="trendAria">
              <svg :viewBox="'0 0 ' + chart.w + ' ' + chart.h" preserveAspectRatio="xMidYMid meet">
                <!-- 横向参考线 -->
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

                <!-- 柱 -->
                <g v-for="bar in chart.bars" :key="bar.date">
                  <rect
                    :x="bar.x"
                    :y="bar.y"
                    :width="bar.w"
                    :height="bar.h"
                    rx="3"
                    :class="bar.active ? 'bar is-today' : 'bar'"
                  >
                    <title>{{ bar.label }}</title>
                  </rect>
                  <text
                    v-if="bar.value > 0"
                    :x="bar.cx"
                    :y="bar.y - 6"
                    text-anchor="middle"
                    class="bar-value"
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

          <article class="card">
            <header class="card-head">
              <h2>订单状态分布</h2>
              <p class="card-note">累计 {{ summary.totalOrders }} 单</p>
            </header>

            <ul class="status-list">
              <li v-for="slice in statuses" :key="slice.status" class="status-row">
                <span class="status-name">
                  <span class="status-dot" :class="'tone-' + slice.status" aria-hidden="true"></span>
                  {{ slice.statusText }}
                </span>
                <span class="status-track">
                  <span
                    class="status-fill"
                    :class="'tone-' + slice.status"
                    :style="{ transform: 'scaleX(' + barRatio(slice.count, maxStatus) + ')' }"
                  ></span>
                </span>
                <span class="status-count tnum">{{ slice.count }}</span>
              </li>
            </ul>
          </article>
        </section>

        <!-- 热销 -->
        <section class="card">
          <header class="card-head">
            <h2>热销菜品</h2>
            <p class="card-note">按累计份数排序，取前 5</p>
          </header>

          <ol v-if="topDishes.length" class="top-list">
            <li v-for="(dish, index) in topDishes" :key="dish.name" class="top-row">
              <span class="rank serif">{{ String(index + 1).padStart(2, '0') }}</span>
              <span class="top-name">{{ dish.name }}</span>
              <span class="top-track">
                <span
                  class="top-fill"
                  :style="{ transform: 'scaleX(' + barRatio(dish.quantity, topDishes[0].quantity) + ')' }"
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

      <!-- 首次加载失败 -->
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

const WEEK_SHORT = ['周日', '周一', '周二', '周三', '周四', '周五', '周六']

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
          key: 'todayOrders',
          label: '今日订单',
          value: s.todayOrders != null ? s.todayOrders : 0,
          foot: '含待付款与已取消',
          tone: ''
        },
        {
          key: 'todayPaid',
          label: '今日成交额',
          prefix: '¥',
          value: moneyCompact(s.todayPaidAmount),
          foot: '只计已支付及之后',
          tone: 'is-accent'
        },
        {
          key: 'waiting',
          label: '待接单',
          value: s.waitingAccept != null ? s.waitingAccept : 0,
          foot: s.waitingAccept > 0 ? '商家需要现在处理' : '当前没有积压',
          tone: s.waitingAccept > 0 ? 'is-warn' : ''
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
    /** 手算 SVG 柱状图，不引图表库（省 1MB，也没必要为 7 根柱子引） */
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
      // 取整到「好看」的刻度上限（1/2/5 × 10^n）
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
      // 最小可见宽度 0.02，避免 1 单看起来像 0
      return Math.max(value / max, value > 0 ? 0.02 : 0)
    },
    load (manual) {
      if (this.loading) return
      this.loading = true
      overview()
        .then(data => {
          this.data = data || null
          this.updatedAt = clock()
          if (manual) {
            // 手动刷新给个轻提示，自动刷新不打扰
            this.$nextTick(() => {})
          }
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
      // 页签不可见时暂停轮询，回来立刻补一次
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
  gap: var(--space-5);
}

/* ---------------- 页头 ---------------- */
.page-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: var(--space-4);
  flex-wrap: wrap;
}

.eyebrow {
  font-size: 11px;
  letter-spacing: 0.16em;
  text-transform: uppercase;
  color: var(--ember-600);
}

.page-head h1 {
  margin-top: 6px;
  font-size: 24px;
  letter-spacing: -0.01em;
  color: var(--ink-900);
}

.sub {
  margin-top: 4px;
  font-size: 12.5px;
  color: var(--ink-400);
}

.head-right {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.toggle {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  height: 30px;
  padding: 0 12px;
  border-radius: var(--r-full);
  font-size: 12px;
  color: var(--ink-500);
  box-shadow: inset 0 0 0 1px var(--line);
  transition: color var(--dur-1) var(--ease-out-quart), box-shadow var(--dur-1) var(--ease-out-quart);
}

.toggle-dot {
  width: 6px;
  height: 6px;
  border-radius: var(--r-full);
  background: var(--ink-300);
  transition: background-color var(--dur-2) var(--ease-out-quart);
}

.toggle.is-on {
  color: var(--ink-700);
  box-shadow: inset 0 0 0 1px var(--line-strong);
}

.toggle.is-on .toggle-dot {
  background: var(--ok-600);
  box-shadow: 0 0 0 3px var(--ok-050);
}

/* ---------------- KPI ---------------- */
.kpis {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: var(--space-3);
}

.kpi-card {
  position: relative;
  padding: var(--space-4) var(--space-5);
  background: var(--surface);
  border-radius: var(--r-lg);
  box-shadow: var(--sh-xs), inset 0 0 0 1px var(--line-soft);
  overflow: hidden;
}

/* 强调态：左侧朱橙脊线，与商家端行脊线同一语言 */
.kpi-card.is-accent::before,
.kpi-card.is-warn::before {
  content: '';
  position: absolute;
  left: 0;
  top: 14px;
  bottom: 14px;
  width: 3px;
  border-radius: 0 3px 3px 0;
}

.kpi-card.is-accent::before {
  background: var(--ember-500);
}

.kpi-card.is-warn::before {
  background: var(--warn-600);
}

.kpi-label {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: var(--ink-500);
}

.kpi-hint {
  font-size: 10.5px;
  color: var(--ink-300);
}

.kpi-value {
  margin-top: 10px;
  font-size: 30px;
  font-weight: 600;
  line-height: 1.1;
  letter-spacing: -0.02em;
  color: var(--ink-900);
}

.kpi-prefix {
  font-size: 17px;
  font-weight: 500;
  margin-right: 1px;
  color: var(--ink-400);
}

.kpi-card.is-accent .kpi-value {
  color: var(--ember-600);
}

.kpi-foot {
  margin-top: 6px;
  font-size: 11.5px;
  color: var(--ink-400);
}

/* ---------------- 卡片 ---------------- */
.grid-2 {
  display: grid;
  grid-template-columns: minmax(0, 1.35fr) minmax(0, 1fr);
  gap: var(--space-3);
}

.card {
  padding: var(--space-5);
  background: var(--surface);
  border-radius: var(--r-lg);
  box-shadow: var(--sh-xs), inset 0 0 0 1px var(--line-soft);
  min-width: 0;
}

.card-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--space-3);
  margin-bottom: var(--space-4);
}

.card-head h2 {
  font-size: 14px;
  font-weight: 600;
  color: var(--ink-800);
}

.card-note {
  font-size: 11.5px;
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

.bar {
  fill: var(--line-strong);
  transition: fill var(--dur-2) var(--ease-out-quart);
}

.bar:hover {
  fill: var(--ink-300);
}

.bar.is-today {
  fill: var(--ember-500);
}

.bar-value {
  font-size: 10.5px;
  fill: var(--ink-600);
  font-variant-numeric: tabular-nums;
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
}

.status-name {
  display: flex;
  align-items: center;
  gap: 7px;
  font-size: 12.5px;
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
  transition: transform var(--dur-3) var(--ease-out-expo);
}

.status-count {
  text-align: right;
  font-size: 12.5px;
  color: var(--ink-700);
}

/* 7 态配色：待处理用品牌色，流转中用蓝，终态用绿/灰/红 */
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
  padding: 9px 0;
  border-bottom: 1px solid var(--line-soft);
}

.top-row:last-child {
  border-bottom: 0;
}

.rank {
  font-size: 12px;
  color: var(--ink-300);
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
  background: var(--ember-400);
  transform-origin: left center;
  transition: transform var(--dur-3) var(--ease-out-expo);
}

.top-qty {
  text-align: right;
  font-size: 12.5px;
  color: var(--ink-600);
}

.top-amount {
  text-align: right;
  font-size: 12.5px;
  color: var(--ink-500);
}

/* ---------------- 说明 / 空态 / 骨架 ---------------- */
.meta {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  font-size: 11.5px;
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
  font-size: 12.5px;
  color: var(--ink-400);
  text-align: center;
}

.empty-card {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: var(--space-3);
}

.skeleton-wrap {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.sk {
  background: var(--surface-2);
  box-shadow: none;
  animation: pulse-soft 1.4s var(--ease-in-out) infinite;
  min-height: 96px;
}

.sk-tall {
  min-height: 260px;
}

/* ---------------- 响应式 ---------------- */
@media (max-width: 1180px) {
  .grid-2 {
    grid-template-columns: minmax(0, 1fr);
  }

  .kpis {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 860px) {
  .page {
    padding: var(--space-4) var(--space-4) var(--space-6);
  }

  .page-head {
    align-items: flex-start;
    flex-direction: column;
  }

  .page-head h1 {
    font-size: 20px;
  }

  .card {
    padding: var(--space-4);
  }
}

@media (max-width: 640px) {
  /* SVG 会整体等比缩小，字号必须按 user unit 放大才看得清 */
  .chart svg .axis-text,
  .chart svg .bar-value {
    font-size: 13px;
  }

  /* 小屏去掉 Y 轴刻度，只留参考线，避免数字挤成一片 */
  .chart svg .axis-text-y {
    display: none;
  }
}

@media (max-width: 560px) {
  .kpis {
    grid-template-columns: minmax(0, 1fr);
  }

  .kpi-value {
    font-size: 26px;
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
