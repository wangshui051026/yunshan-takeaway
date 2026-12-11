<template>
  <AppShell title="财务报表">
    <div class="page">
      <!-- 时间段选择 -->
      <div class="toolbar">
        <div class="range-tabs">
          <button
            v-for="r in ranges"
            :key="r.key"
            class="range-btn"
            :class="{ 'is-on': range === r.key }"
            @click="switchRange(r.key)"
          >{{ r.label }}</button>
        </div>
        <div class="custom-range">
          <input v-model="from" type="date" @change="onRangeChange" />
          <span class="tilde">—</span>
          <input v-model="to" type="date" @change="onRangeChange" />
        </div>
        <button class="btn btn-ghost btn-sm ys-pressable" :disabled="exporting" @click="exportCsv">
          {{ exporting ? '导出中…' : '导出 CSV' }}
        </button>
      </div>

      <!-- 核心指标 -->
      <div class="ys-bento stat-row">
        <div class="ys-stat b-3">
          <span class="ys-stat-label">收款总额</span>
          <span class="ys-stat-value">¥{{ money(summary.grossAmount || 0) }}</span>
          <span class="ys-stat-hint">{{ summary.growthText || '—' }}</span>
        </div>
        <div class="ys-stat b-3">
          <span class="ys-stat-label">退款金额</span>
          <span class="ys-stat-value tone-danger">¥{{ money(summary.refundAmount || 0) }}</span>
          <span class="ys-stat-hint">{{ summary.refundCount || 0 }} 笔</span>
        </div>
        <div class="ys-stat b-3">
          <span class="ys-stat-label">净收入</span>
          <span class="ys-stat-value">¥{{ money(summary.netAmount || 0) }}</span>
          <span class="ys-stat-hint">收款 - 退款</span>
        </div>
        <div class="ys-stat b-3">
          <span class="ys-stat-label">客单价</span>
          <span class="ys-stat-value">¥{{ money(summary.avgTicket || 0) }}</span>
          <span class="ys-stat-hint">{{ summary.paidCount || 0 }} 笔已支付</span>
        </div>
      </div>

      <!-- 营收趋势 -->
      <section class="card">
        <header class="card-head">
          <h2>营收趋势</h2>
          <div class="seg">
            <button
              v-for="g in granularities"
              :key="g.value"
              class="seg-btn"
              :class="{ 'is-on': granularity === g.value }"
              @click="switchGranularity(g.value)"
            >{{ g.label }}</button>
          </div>
        </header>

        <div v-if="trend.length === 0" class="empty">
          <p class="empty-title">这段时间没有营收数据</p>
          <p class="empty-sub">换个时间段看看</p>
        </div>

        <div v-else class="chart-wrap">
          <svg class="chart" :viewBox="`0 0 ${CW} ${CH}`" preserveAspectRatio="none" role="img">
            <!-- 参考线 -->
            <line
              v-for="(gl, i) in gridLines"
              :key="'g' + i"
              x1="0" :x2="CW" :y1="gl.y" :y2="gl.y"
              class="grid"
            />
            <!-- 柱子 -->
            <rect
              v-for="(p, i) in trendBars"
              :key="p.label"
              :x="p.x" :y="p.y" :width="p.w" :height="p.h"
              rx="3"
              class="bar"
              :class="{ 'is-peak': p.isPeak }"
            >
              <title>{{ p.label }} · ¥{{ money(p.amount) }} · {{ p.count }} 单</title>
            </rect>
          </svg>
          <div class="axis">
            <span v-for="p in trend" :key="'a' + p.label" class="axis-label">{{ p.label }}</span>
          </div>
        </div>
      </section>

      <div class="two-col">
        <!-- 时段分布 -->
        <section class="card">
          <header class="card-head">
            <h2>时段分布</h2>
            <span class="card-sub">看出哪天该多备人</span>
          </header>
          <div v-if="hourly.every(h => !h.orderCount)" class="empty empty-sm">
            <p class="empty-title">这一天没有订单</p>
          </div>
          <div v-else class="hourly">
            <div v-for="h in hourly" :key="h.hour" class="hour-col" :title="`${h.hour}:00 · ${h.orderCount} 单`">
              <span class="hour-bar" :style="{ height: hourHeight(h) + '%' }"></span>
              <span class="hour-label" :class="{ 'is-major': h.hour % 3 === 0 }">
                {{ h.hour % 3 === 0 ? h.hour : '' }}
              </span>
            </div>
          </div>
        </section>

        <!-- 支付方式 -->
        <section class="card">
          <header class="card-head">
            <h2>支付方式</h2>
          </header>
          <div v-if="payments.length === 0" class="empty empty-sm">
            <p class="empty-title">没有支付记录</p>
          </div>
          <ul v-else class="share-list">
            <li v-for="(p, i) in payments" :key="p.method" class="share-row">
              <span class="share-dot" :class="'tone-' + (i % 4)"></span>
              <span class="share-name">{{ p.payMethodText }}</span>
              <span class="share-bar">
                <span class="share-fill ys-hbar" :class="'tone-' + (i % 4)" :style="{ width: p.percent + '%' }"></span>
              </span>
              <span class="share-num tnum">{{ p.orderCount }} 笔</span>
              <span class="share-pct tnum">{{ p.percent }}%</span>
            </li>
          </ul>
        </section>
      </div>

      <div class="two-col">
        <!-- 分类销售 -->
        <section class="card">
          <header class="card-head">
            <h2>分类销售</h2>
          </header>
          <div v-if="categories.length === 0" class="empty empty-sm">
            <p class="empty-title">没有销售数据</p>
          </div>
          <ul v-else class="share-list">
            <li v-for="(c, i) in categories" :key="c.categoryName" class="share-row">
              <span class="share-dot" :class="'tone-' + (i % 5)"></span>
              <span class="share-name">{{ c.categoryName }}</span>
              <span class="share-bar">
                <span class="share-fill ys-hbar" :class="'tone-' + (i % 5)" :style="{ width: c.percent + '%' }"></span>
              </span>
              <span class="share-num tnum">{{ c.quantity }} 份</span>
              <span class="share-amount tnum">¥{{ money(c.amount) }}</span>
            </li>
          </ul>
        </section>

        <!-- 菜品排行 -->
        <section class="card">
          <header class="card-head">
            <h2>菜品排行</h2>
            <span class="card-sub">按份数</span>
          </header>
          <div v-if="dishes.length === 0" class="empty empty-sm">
            <p class="empty-title">没有销售数据</p>
          </div>
          <ol v-else class="rank-list">
            <li v-for="(d, i) in dishes" :key="d.dishId || d.name" class="rank-row">
              <span class="rank-no" :class="{ 'is-top': i < 3 }">{{ i + 1 }}</span>
              <span class="rank-name">{{ d.name }}</span>
              <span class="rank-bar">
                <span class="rank-fill ys-hbar" :style="{ width: dishWidth(d) + '%' }"></span>
              </span>
              <span class="rank-qty tnum">{{ d.quantity }} 份</span>
              <span class="rank-amt tnum">¥{{ money(d.amount) }}</span>
            </li>
          </ol>
        </section>
      </div>

      <div class="two-col">
        <!-- 退款原因 -->
        <section class="card">
          <header class="card-head">
            <h2>退款原因</h2>
            <span class="card-sub">{{ refundStats.count || 0 }} 笔 · ¥{{ money(refundStats.amount || 0) }}</span>
          </header>
          <div v-if="reasons.length === 0" class="empty empty-sm">
            <p class="empty-title">这段时间没有退款</p>
            <p class="empty-sub">挺好</p>
          </div>
          <ul v-else class="reason-list">
            <li v-for="r in reasons" :key="r.reason" class="reason-row">
              <span class="reason-text">{{ r.reason || '未填写' }}</span>
              <span class="reason-count tnum">{{ r.count }} 次</span>
            </li>
          </ul>
        </section>

        <!-- 复购分析 -->
        <section class="card">
          <header class="card-head">
            <h2>复购分析</h2>
          </header>
          <div class="retention">
            <div class="ret-main">
              <span class="ret-value serif">{{ retention.repeatRate || 0 }}<span class="ret-unit">%</span></span>
              <span class="ret-label">复购率</span>
            </div>
            <div class="ret-detail">
              <div class="ret-item">
                <span class="ret-k">新客</span>
                <span class="ret-v tnum">{{ retention.newCustomers || 0 }} 人</span>
              </div>
              <div class="ret-item">
                <span class="ret-k">老客</span>
                <span class="ret-v tnum">{{ retention.returningCustomers || 0 }} 人</span>
              </div>
              <div class="ret-item">
                <span class="ret-k">下单总人数</span>
                <span class="ret-v tnum">{{ retention.totalCustomers || 0 }} 人</span>
              </div>
            </div>
          </div>
        </section>
      </div>

      <!-- 星期规律 -->
      <section class="card">
        <header class="card-head">
          <h2>星期规律</h2>
          <span class="card-sub">哪几天生意好，备货心里有数</span>
        </header>
        <div v-if="weekday.length === 0" class="empty empty-sm">
          <p class="empty-title">数据不足</p>
        </div>
        <div v-else class="weekday">
          <div v-for="w in weekday" :key="w.weekday" class="wd-col">
            <span class="wd-bar-wrap">
              <span class="wd-bar ys-hbar" :style="{ height: wdHeight(w) + '%' }"></span>
            </span>
            <span class="wd-label">{{ w.weekdayText }}</span>
            <span class="wd-val tnum">¥{{ money(w.avgAmount || 0) }}</span>
          </div>
        </div>
      </section>
    </div>
  </AppShell>
</template>

<script>
import AppShell from '../components/AppShell.vue'
import { money } from '../utils/format'
import {
  revenueReport, revenueTrend, hourlyDistribution, categorySales,
  dishRanking, paymentMethods, refundReasons, weekdayPattern, retentionReport,
  listRefunds, exportFinanceCsv
} from '../api/shopExt'

const CW = 640
const CH = 180
const PAD = 8

function isoDate (d) {
  const m = String(d.getMonth() + 1).padStart(2, '0')
  const day = String(d.getDate()).padStart(2, '0')
  return `${d.getFullYear()}-${m}-${day}`
}

export default {
  name: 'FinanceReport',
  components: { AppShell },
  data () {
    const today = new Date()
    const start = new Date()
    start.setDate(today.getDate() - 13)
    return {
      CW,
      CH,
      range: '14d',
      from: isoDate(start),
      to: isoDate(today),
      granularity: 'day',
      ranges: [
        { key: 'today', label: '今日' },
        { key: '7d', label: '近 7 天' },
        { key: '14d', label: '近 14 天' },
        { key: '30d', label: '近 30 天' }
      ],
      granularities: [
        { value: 'day', label: '按天' },
        { value: 'week', label: '按周' },
        { value: 'month', label: '按月' }
      ],
      summary: {},
      trend: [],
      hourly: [],
      categories: [],
      dishes: [],
      payments: [],
      reasons: [],
      weekday: [],
      retention: {},
      refundStats: {},
      exporting: false
    }
  },
  computed: {
    /** 趋势柱子的位置与高度。峰值单独高亮，让用户一眼看到最好那天。 */
    trendBars () {
      const list = this.trend
      if (list.length === 0) return []
      const max = Math.max(...list.map(p => Number(p.amount) || 0), 1)
      const slot = CW / list.length
      const barW = Math.max(4, slot * 0.62)
      const maxIdx = list.reduce((best, p, i) =>
        (Number(p.amount) || 0) > (Number(list[best].amount) || 0) ? i : best, 0)
      return list.map((p, i) => {
        const amount = Number(p.amount) || 0
        const h = max === 0 ? 0 : (amount / max) * (CH - PAD * 2)
        return {
          label: p.label,
          amount,
          count: p.count,
          x: i * slot + (slot - barW) / 2,
          y: CH - PAD - h,
          w: barW,
          h: Math.max(h, amount > 0 ? 2 : 0),
          isPeak: i === maxIdx && amount > 0
        }
      })
    },
    /** 四条参考线：0 / 33 / 66 / 100%。 */
    gridLines () {
      return [0, 1, 2, 3].map(i => ({ y: PAD + (CH - PAD * 2) * (i / 3) }))
    }
  },
  created () {
    this.loadAll()
  },
  methods: {
    money,
    deltaText (d) {
      if (d === null || d === undefined) return '—'
      const n = Number(d)
      if (!isFinite(n)) return '—'
      return (n >= 0 ? '+' : '') + n.toFixed(1) + '%'
    },
    deltaClass (d) {
      if (d === null || d === undefined) return ''
      return Number(d) >= 0 ? 'is-up' : 'is-down'
    },
    hourHeight (h) {
      const max = Math.max(...this.hourly.map(x => x.orderCount || 0), 1)
      return Math.round(((h.orderCount || 0) / max) * 100)
    },
    dishWidth (d) {
      const max = Math.max(...this.dishes.map(x => x.quantity || 0), 1)
      return Math.round(((d.quantity || 0) / max) * 100)
    },
    wdHeight (w) {
      const max = Math.max(...this.weekday.map(x => Number(x.avgAmount) || 0), 1)
      return Math.round(((Number(w.avgAmount) || 0) / max) * 100)
    },
    switchRange (key) {
      this.range = key
      const today = new Date()
      const end = isoDate(today)
      let start = new Date()
      if (key === 'today') start = today
      else if (key === '7d') start.setDate(today.getDate() - 6)
      else if (key === '14d') start.setDate(today.getDate() - 13)
      else start.setDate(today.getDate() - 29)
      this.from = isoDate(start)
      this.to = end
      this.loadAll()
    },
    onRangeChange () {
      this.range = 'custom'
      this.loadAll()
    },
    switchGranularity (g) {
      this.granularity = g
      this.loadTrend()
    },
    loadAll () {
      this.loadTrend()
      this.loadSummary()
      this.loadBreakdowns()
    },
    loadTrend () {
      revenueTrend(this.from, this.to, this.granularity)
        .then(list => { this.trend = list || [] })
        .catch(() => { this.trend = [] })
    },
    loadSummary () {
      revenueReport(this.from, this.to)
        .then(s => { this.summary = s || {} })
        .catch(() => {})
    },
    loadBreakdowns () {
      const f = this.from
      const t = this.to
      hourlyDistribution(t).then(h => { this.hourly = this.fillHours(h) }).catch(() => {})
      categorySales(f, t).then(c => { this.categories = c || [] }).catch(() => {})
      dishRanking(f, t, 10).then(d => { this.dishes = d || [] }).catch(() => {})
      paymentMethods(f, t).then(p => { this.payments = p || [] }).catch(() => {})
      refundReasons(f, t).then(r => { this.reasons = r || [] }).catch(() => {})
      weekdayPattern(f, t).then(w => { this.weekday = w || [] }).catch(() => {})
      retentionReport(f, t).then(x => { this.retention = x || {} }).catch(() => {})
      listRefunds(f, t).then(list => {
        const arr = list || []
        this.refundStats = {
          count: arr.length,
          amount: arr.reduce((s, r) => s + Number(r.amount || 0), 0)
        }
      }).catch(() => {})
    },
    /**
     * 补齐 24 小时。
     *
     * 后端只返回有单的小时，前端补齐后 24 根柱子才能均匀排布 ——
     * 否则「3 点有单、14 点有单」会被画成相邻两根，看不出中间的空白。
     */
    fillHours (list) {
      const map = {}
      ;(list || []).forEach(x => { map[Number(x.hour)] = x })
      const out = []
      for (let h = 0; h < 24; h++) {
        out.push(map[h] || { hour: h, orderCount: 0, amount: 0 })
      }
      return out
    },
    exportCsv () {
      this.exporting = true
      exportFinanceCsv(this.from, this.to)
        .then(blob => {
          // 用 blob 下载：能带 Authorization 头，window.open 不行
          const url = window.URL.createObjectURL(new Blob([blob]))
          const a = document.createElement('a')
          a.href = url
          a.download = `云膳对账_${this.from}_${this.to}.csv`
          document.body.appendChild(a)
          a.click()
          document.body.removeChild(a)
          window.URL.revokeObjectURL(url)
        })
        .catch(() => {})
        .finally(() => { this.exporting = false })
    }
  }
}
</script>

<style scoped>
.page { padding: var(--space-5); max-width: 1240px; }

/* ---------- 工具条 ---------- */
.toolbar {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  margin-bottom: var(--space-4);
  flex-wrap: wrap;
}

.range-tabs {
  display: inline-flex;
  padding: 3px;
  background: var(--surface-2);
  border-radius: var(--r-full);
}

.range-btn {
  padding: 6px 16px;
  border: 0;
  background: transparent;
  border-radius: var(--r-full);
  font-size: var(--fs-sm);
  color: var(--ink-500);
  cursor: pointer;
  transition: background-color 150ms ease, color 150ms ease;
}

.range-btn.is-on {
  background: var(--card);
  color: var(--ink-900);
  font-weight: 600;
  box-shadow: var(--sh-xs);
}

.custom-range { display: flex; align-items: center; gap: 6px; }

.custom-range input {
  padding: 6px 10px;
  border: 1px solid var(--line);
  border-radius: var(--r-full);
  font-size: var(--fs-sm);
  background: var(--card);
  font-family: inherit;
}

.tilde { color: var(--ink-300); font-size: var(--fs-sm); }

/* ---------- 指标 ---------- */
.stat-row { margin-bottom: var(--space-4); }

.tone-danger { color: var(--danger-600); }

.is-up { color: var(--ok-600); }
.is-down { color: var(--danger-600); }

/* ---------- 卡片 ---------- */
.card {
  background: var(--card);
  border-radius: var(--r-lg);
  box-shadow: var(--sh-sm), inset 0 0 0 1px var(--line-soft);
  padding: var(--space-5);
  margin-bottom: var(--space-4);
}

.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  margin-bottom: var(--space-4);
}

.card-head h2 { font-size: var(--fs-h2); font-weight: 650; }
.card-sub { font-size: var(--fs-sm); color: var(--ink-400); }

.seg {
  display: inline-flex;
  padding: 3px;
  background: var(--surface-2);
  border-radius: var(--r-full);
}

.seg-btn {
  padding: 4px 12px;
  border: 0;
  background: transparent;
  border-radius: var(--r-full);
  font-size: var(--fs-xs);
  color: var(--ink-500);
  cursor: pointer;
}

.seg-btn.is-on {
  background: var(--card);
  color: var(--ink-900);
  font-weight: 600;
  box-shadow: var(--sh-xs);
}

/* ---------- 趋势图 ---------- */
.chart-wrap { padding-top: var(--space-2); }

.chart {
  width: 100%;
  /* 高度必须与 viewBox 的比例一致，否则 preserveAspectRatio=none 会把柱子
     拉伸到超出容器（验收时出现过：柱顶被卡片裁掉）。
     这里去掉固定 height，让 SVG 按 viewBox 的 640:180 比例自适应。 */
  height: auto;
  aspect-ratio: 640 / 180;
  display: block;
  overflow: hidden;
}

.grid {
  stroke: var(--line-soft);
  stroke-width: 1;
  vector-effect: non-scaling-stroke;
}

/* 与 Stats.vue 一致：SVG 柱不做入场动画。
   动画挂起（后台页签/省电/截图）会把柱子停在 scaleY(0)，整图变空白。 */
.bar {
  fill: var(--ink-300);
  transition: fill 150ms ease;
}

.bar:hover { fill: var(--ink-600); }
.bar.is-peak { fill: var(--ember-500); }
.bar.is-peak:hover { fill: var(--ember-600); }

.axis {
  display: flex;
  justify-content: space-between;
  margin-top: 6px;
}

.axis-label {
  flex: 1;
  text-align: center;
  font-size: 10px;
  color: var(--ink-300);
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}

/* ---------- 双列 ---------- */
.two-col {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: var(--space-4);
}

.two-col .card { margin-bottom: var(--space-4); }

/* ---------- 时段分布 ---------- */
.hourly {
  display: flex;
  align-items: flex-end;
  gap: 3px;
  height: 130px;
}

.hour-col {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: flex-end;
  height: 100%;
  gap: 4px;
}

.hour-bar {
  width: 100%;
  min-height: 2px;
  border-radius: 2px 2px 0 0;
  background: linear-gradient(180deg, var(--ember-400), var(--ember-600));
  transition: height 250ms var(--ease-smooth-out);
}

.hour-label {
  font-size: 8px;
  color: var(--ink-300);
  height: 10px;
  font-variant-numeric: tabular-nums;
}

.hour-label.is-major { color: var(--ink-400); font-weight: 600; }

/* ---------- 分享条 ---------- */
.share-list { list-style: none; }

.share-row {
  display: grid;
  grid-template-columns: 8px 72px 1fr 56px 44px;
  gap: 10px;
  align-items: center;
  padding: 7px 0;
  font-size: var(--fs-sm);
}

.share-dot {
  width: 8px;
  height: 8px;
  border-radius: 2px;
}

.share-dot.tone-0 { background: var(--ember-500); }
.share-dot.tone-1 { background: var(--info-600); }
.share-dot.tone-2 { background: var(--ok-600); }
.share-dot.tone-3 { background: var(--warn-600); }
.share-dot.tone-4 { background: var(--ink-400); }

.share-name {
  color: var(--ink-700);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.share-bar {
  height: 6px;
  border-radius: var(--r-full);
  background: var(--surface-2);
  overflow: hidden;
}

.share-fill {
  display: block;
  height: 100%;
  border-radius: var(--r-full);
  transform-origin: left center;
}

.share-fill.tone-0 { background: var(--ember-500); }
.share-fill.tone-1 { background: var(--info-600); }
.share-fill.tone-2 { background: var(--ok-600); }
.share-fill.tone-3 { background: var(--warn-600); }
.share-fill.tone-4 { background: var(--ink-400); }

.share-num, .share-pct {
  text-align: right;
  font-size: var(--fs-xs);
  color: var(--ink-400);
}

.share-amount {
  text-align: right;
  font-size: var(--fs-xs);
  color: var(--ink-500);
}

/* ---------- 排行 ---------- */
.rank-list { list-style: none; }

.rank-row {
  display: grid;
  grid-template-columns: 22px 1fr 96px 44px 62px;
  gap: 10px;
  align-items: center;
  padding: 6px 0;
  font-size: var(--fs-sm);
}

.rank-no {
  font-size: var(--fs-xs);
  color: var(--ink-300);
  text-align: center;
  font-variant-numeric: tabular-nums;
}

.rank-no.is-top {
  color: var(--ember-600);
  font-weight: 700;
}

.rank-name {
  color: var(--ink-700);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.rank-bar {
  height: 5px;
  border-radius: var(--r-full);
  background: var(--surface-2);
  overflow: hidden;
}

.rank-fill {
  display: block;
  height: 100%;
  border-radius: var(--r-full);
  background: linear-gradient(90deg, var(--ember-400), var(--ember-600));
  transform-origin: left center;
}

.rank-qty, .rank-amt {
  text-align: right;
  font-size: var(--fs-xs);
  color: var(--ink-400);
}

/* ---------- 退款原因 ---------- */
.reason-list { list-style: none; }

.reason-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  padding: 8px 0;
  border-bottom: 1px solid var(--line-soft);
  font-size: var(--fs-sm);
}

.reason-row:last-child { border-bottom: 0; }
.reason-text { color: var(--ink-600); }
.reason-count { color: var(--ink-400); font-size: var(--fs-xs); }

/* ---------- 复购 ---------- */
.retention {
  display: flex;
  align-items: center;
  gap: var(--space-6);
}

.ret-main { text-align: center; }

.ret-value {
  display: block;
  font-size: 40px;
  font-weight: 600;
  color: var(--ember-600);
  line-height: 1;
  font-variant-numeric: tabular-nums;
}

.ret-unit { font-size: 18px; margin-left: 1px; }

.ret-label {
  display: block;
  margin-top: 6px;
  font-size: var(--fs-xs);
  color: var(--ink-400);
}

.ret-detail {
  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.ret-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: var(--fs-sm);
  padding-bottom: 8px;
  border-bottom: 1px dashed var(--line-soft);
}

.ret-item:last-child { border-bottom: 0; padding-bottom: 0; }
.ret-k { color: var(--ink-400); }
.ret-v { color: var(--ink-800); font-weight: 600; }

/* ---------- 星期 ---------- */
.weekday {
  display: flex;
  align-items: flex-end;
  gap: var(--space-3);
  height: 140px;
}

.wd-col {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: flex-end;
  height: 100%;
  gap: 5px;
}

.wd-bar-wrap {
  width: 100%;
  flex: 1;
  display: flex;
  align-items: flex-end;
}

.wd-bar {
  width: 100%;
  min-height: 3px;
  border-radius: 3px 3px 0 0;
  background: linear-gradient(180deg, var(--ember-400), var(--ember-600));
  transform-origin: bottom center;
  transition: height 250ms var(--ease-smooth-out);
}

.wd-label {
  font-size: var(--fs-xs);
  color: var(--ink-500);
  font-weight: 600;
}

.wd-val {
  font-size: 9px;
  color: var(--ink-300);
  font-variant-numeric: tabular-nums;
}

/* ---------- 空态 ---------- */
.empty { padding: var(--space-7) var(--space-5); text-align: center; }
.empty-sm { padding: var(--space-5) var(--space-3); }
.empty-title { font-size: 14px; font-weight: 600; color: var(--ink-700); }
.empty-sub { margin-top: 5px; font-size: var(--fs-sm); color: var(--ink-400); }

@media (max-width: 980px) {
  .two-col { grid-template-columns: 1fr; }
  .stat-row { grid-template-columns: 1fr 1fr; }
  .stat-row > * { grid-column: span 1; }
}
</style>
