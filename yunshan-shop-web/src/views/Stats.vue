<template>
  <AppShell>
    <div class="page">
      <!-- 控制带：今日营业额是唯一主角，其余指标用发丝线分隔 -->
      <header class="hero">
        <span class="aura" aria-hidden="true"></span>

        <div class="hero-lead">
          <p class="eyebrow">经营统计</p>
          <div class="hero-num-row">
            <span class="hero-cur">¥</span>
            <span class="hero-num">{{ money(summary.todayAmount) }}</span>
          </div>
          <p class="hero-sub">
            今日营业额<span class="dot">·</span>{{ todayLabel }}
            <span v-if="summary.pending > 0" class="pending">还有 {{ summary.pending }} 笔待接单</span>
          </p>
        </div>

        <div class="hero-metrics">
          <div class="metric">
            <span class="metric-label">今日订单</span>
            <span class="metric-value">{{ summary.todayOrders }}<em>单</em></span>
          </div>
          <div class="metric">
            <span class="metric-label">今日客单价</span>
            <span class="metric-value"><i>¥</i>{{ money(summary.avgTicket) }}</span>
          </div>
          <div class="metric">
            <span class="metric-label">累计营业额</span>
            <span class="metric-value"><i>¥</i>{{ moneyCompact(summary.totalAmount) }}</span>
          </div>
        </div>
      </header>

      <div class="toolbar">
        <p class="toolbar-note">营业额只算「已付款」的单 —— 待付款、已取消、已退款一律不计。</p>
        <div class="seg-group" role="group" aria-label="趋势区间">
          <button
            v-for="opt in ranges"
            :key="opt"
            type="button"
            class="seg"
            :class="{ 'is-on': days === opt }"
            @click="pickRange(opt)"
          >{{ opt }} 天</button>
        </div>
      </div>

      <!-- 趋势 -->
      <section class="card chart-card" aria-label="营业额趋势">
        <header class="card-head">
          <h2>营业额趋势</h2>
          <span class="card-sub">
            近 {{ days }} 天合计 ¥{{ money(sumAmount) }}<span class="dot">·</span>{{ sumOrders }} 单
          </span>
        </header>

        <div class="chart">
          <svg v-if="trend.length" viewBox="0 0 640 190" preserveAspectRatio="none" role="img">
            <!-- 参考线 -->
            <line
              v-for="(line, i) in gridLines"
              :key="'g' + i"
              :x1="PAD_L"
              :x2="W - PAD_R"
              :y1="line.y"
              :y2="line.y"
              class="grid"
            />
            <g v-for="(p, i) in bars" :key="p.date">
              <rect
                :x="p.x"
                :y="p.y"
                :width="p.w"
                :height="p.h"
                rx="4"
                class="bar"
                :class="{ 'is-today': i === bars.length - 1, 'is-zero': p.amount === 0 }"
                :style="{ '--i': i }"
              >
                <title>{{ p.date }} · {{ p.orderCount }} 单 · ¥{{ money(p.amount) }}</title>
              </rect>
            </g>
          </svg>
          <div class="axis">
            <span v-for="(p, i) in trend" :key="'x' + p.date" class="axis-label" :class="{ 'is-muted': !showLabel(i) }">
              {{ shortDate(p.date) }}
            </span>
          </div>
        </div>
      </section>

      <div class="grid-2">
        <!-- 菜品排行 -->
        <section class="card" aria-label="菜品排行">
          <header class="card-head">
            <h2>菜品排行</h2>
            <span class="card-sub">按份数</span>
          </header>

          <ol v-if="topDishes.length" class="rank">
            <li v-for="(d, i) in topDishes" :key="d.dishId" class="rank-row" :style="{ '--i': i }">
              <span class="rank-no" :class="{ 'is-top': i === 0 }">{{ i + 1 }}</span>
              <span class="rank-name">{{ d.name }}</span>
              <span class="rank-bar">
                <span class="rank-fill ys-hbar" :style="{ width: rankWidth(d) }"></span>
              </span>
              <span class="rank-num">{{ d.quantity }}<em>份</em></span>
              <span class="rank-amount">¥{{ money(d.amount) }}</span>
            </li>
          </ol>
          <p v-else class="empty-line">还没有卖出过菜，等第一单。</p>
        </section>

        <!-- 分类占比 -->
        <section class="card" aria-label="分类占比">
          <header class="card-head">
            <h2>分类占比</h2>
            <span class="card-sub">按单品份数</span>
          </header>

          <div v-if="categoryShare.length" class="share">
            <div class="share-bar">
              <span
                v-for="(s, i) in categoryShare"
                :key="s.name"
                class="share-seg"
                :class="'tone-' + (i % 5)"
                :style="{ width: s.percent + '%' }"
                :title="s.name + ' ' + s.percent + '%'"
              ></span>
            </div>
            <ul class="legend">
              <li v-for="(s, i) in categoryShare" :key="'l' + s.name" class="legend-item">
                <span class="dot-mark" :class="'tone-' + (i % 5)"></span>
                <span class="legend-name">{{ s.name }}</span>
                <span class="legend-num">{{ s.percent }}%</span>
                <span class="legend-qty">{{ s.quantity }} 份</span>
              </li>
            </ul>
          </div>
          <p v-else class="empty-line">暂无销量数据。</p>
        </section>
      </div>

      <!-- 套餐排行：与菜品榜并列而不是混排（颗粒度不同） -->
      <section class="card card-setmeal" aria-label="套餐排行">
        <header class="card-head">
          <h2>套餐排行</h2>
          <span class="card-sub">按份数 · 不含在「菜品排行」里</span>
        </header>

        <ol v-if="topSetmeals.length" class="rank">
          <li v-for="(s, i) in topSetmeals" :key="s.setmealId" class="rank-row" :style="{ '--i': i }">
            <span class="rank-no" :class="{ 'is-top': i === 0 }">{{ i + 1 }}</span>
            <span class="rank-name">
              {{ s.name }}
              <em class="tag-setmeal">套餐</em>
            </span>
            <span class="rank-bar">
              <span class="rank-fill ys-hbar" :style="{ width: setmealWidth(s) }"></span>
            </span>
            <span class="rank-num">{{ s.quantity }}<em>份</em></span>
            <span class="rank-amount">¥{{ money(s.amount) }}</span>
          </li>
        </ol>
        <p v-else class="empty-line">还没有卖出过套餐。开一个「主食 + 一荤一素」的组合通常最先动销。</p>
      </section>

      <p class="foot-note">
        数据每次进来都重新算 —— 下完单回到这页就是新的，不做缓存。
        营业额含套餐单；「菜品排行」与「分类占比」只算单品，套餐单独在下面一栏，两种颗粒度不混排。
      </p>
    </div>
  </AppShell>
</template>

<script>
import AppShell from '../components/AppShell.vue'
import { money, moneyCompact, todayLabel } from '../utils/format'
import { getStats } from '../api/shopDish'

const W = 640
const H = 190
const PAD_L = 8
const PAD_R = 8
const PAD_T = 14
const PAD_B = 10

export default {
  name: 'ShopStats',
  components: { AppShell },
  data () {
    return {
      days: 14,
      ranges: [7, 14, 30],
      summary: {
        todayAmount: 0,
        todayOrders: 0,
        avgTicket: 0,
        pending: 0,
        totalAmount: 0,
        totalOrders: 0
      },
      trend: [],
      topDishes: [],
      topSetmeals: [],
      categoryShare: [],
      loading: true
    }
  },
  computed: {
    todayLabel,
    sumAmount () {
      return this.trend.reduce((acc, p) => acc + Number(p.amount || 0), 0)
    },
    sumOrders () {
      return this.trend.reduce((acc, p) => acc + Number(p.orderCount || 0), 0)
    },
    maxAmount () {
      return this.trend.reduce((max, p) => Math.max(max, Number(p.amount || 0)), 0)
    },
    topQuantity () {
      return this.topDishes.reduce((max, d) => Math.max(max, d.quantity), 0)
    },
    topSetmealQuantity () {
      return this.topSetmeals.reduce((max, s) => Math.max(max, s.quantity), 0)
    },
    gridLines () {
      return [0.25, 0.5, 0.75].map(ratio => ({
        y: PAD_T + (H - PAD_T - PAD_B) * ratio
      }))
    },
    bars () {
      const n = this.trend.length
      if (!n) return []
      const inner = W - PAD_L - PAD_R
      const slot = inner / n
      // 柱子最多 26px，天数少时不要拉成一片色块
      const w = Math.min(26, slot * 0.62)
      const usable = H - PAD_T - PAD_B
      const max = this.maxAmount || 1
      return this.trend.map((p, i) => {
        const amount = Number(p.amount || 0)
        const h = amount === 0 ? 2 : Math.max(4, (amount / max) * usable)
        return {
          date: p.date,
          orderCount: p.orderCount,
          amount,
          x: PAD_L + slot * i + (slot - w) / 2,
          y: H - PAD_B - h,
          w,
          h
        }
      })
    }
  },
  created () {
    this.load()
  },
  methods: {
    money,
    moneyCompact,

    async load () {
      this.loading = true
      try {
        const data = await getStats(this.days)
        this.summary = data.summary
        this.trend = data.trend || []
        this.topDishes = data.topDishes || []
        this.topSetmeals = data.topSetmeals || []
        this.categoryShare = data.categoryShare || []
      } catch (e) {
        // 请求层已提示
      } finally {
        this.loading = false
      }
    },

    pickRange (days) {
      if (this.days === days) return
      this.days = days
      this.load()
    },

    shortDate (date) {
      return date.slice(5).replace('-', '/')
    },

    /** 30 天时标签太挤，隔一个显示一个 */
    showLabel (i) {
      if (this.trend.length <= 14) return true
      return i % 3 === 0 || i === this.trend.length - 1
    },

    rankWidth (dish) {
      if (!this.topQuantity) return '0%'
      return Math.max(4, Math.round((dish.quantity / this.topQuantity) * 100)) + '%'
    },

    /** 套餐榜单独按自己的最大值缩放：和菜品共用分母会让套餐柱看起来永远很短 */
    setmealWidth (setmeal) {
      if (!this.topSetmealQuantity) return '0%'
      return Math.max(4, Math.round((setmeal.quantity / this.topSetmealQuantity) * 100)) + '%'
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

/* ---------------- 控制带 ---------------- */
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
  left: -16%;
  bottom: -60%;
  width: 58%;
  aspect-ratio: 1;
  border-radius: 50%;
  background: radial-gradient(circle at 50% 50%, rgba(200, 69, 43, 0.36), transparent 66%);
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
  gap: 6px;
  margin-top: 10px;
}

.hero-cur {
  font-family: var(--font-serif);
  font-size: 22px;
  color: rgba(246, 241, 233, 0.55);
}

.hero-num {
  font-family: var(--font-serif);
  font-size: clamp(40px, 4.6vw, 58px);
  line-height: 0.95;
  letter-spacing: -0.03em;
  color: #fff;
  font-variant-numeric: tabular-nums;
}

.hero-sub {
  margin-top: 10px;
  font-size: 11.5px;
  color: rgba(246, 241, 233, 0.38);
}

.hero-sub .dot {
  margin: 0 6px;
}

.pending {
  margin-left: 10px;
  padding: 2px 8px;
  border-radius: var(--r-full);
  background: rgba(245, 197, 107, 0.16);
  color: #f5c56b;
  font-size: 11px;
}

.hero-metrics {
  display: flex;
  align-items: stretch;
  gap: 0;
  flex: none;
}

.metric {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 0 var(--space-5);
  border-left: 1px solid rgba(246, 241, 233, 0.12);
}

.metric:first-child {
  border-left: 0;
}

.metric-label {
  font-size: 10.5px;
  letter-spacing: 0.06em;
  color: rgba(246, 241, 233, 0.4);
}

.metric-value {
  font-family: var(--font-serif);
  font-size: 21px;
  color: #f6f1e9;
  font-variant-numeric: tabular-nums;
}

.metric-value em,
.metric-value i {
  font-style: normal;
  font-size: 11px;
  color: rgba(246, 241, 233, 0.45);
  margin: 0 2px;
}

/* ---------------- 工具条 ---------------- */
.toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-4);
  margin-top: var(--space-5);
  flex-wrap: wrap;
}

.toolbar-note {
  font-size: 11.5px;
  color: var(--ink-400);
}

.seg-group {
  display: inline-flex;
  padding: 3px;
  border-radius: var(--r-full);
  background: var(--surface-2);
  box-shadow: inset 0 0 0 1px var(--line-soft);
}

.seg {
  height: 28px;
  padding: 0 13px;
  border-radius: var(--r-full);
  font-size: 12px;
  color: var(--ink-500);
}

.seg.is-on {
  background: var(--card);
  color: var(--ink-900);
  font-weight: 650;
  box-shadow: 0 1px 2px rgba(20, 17, 14, 0.1);
}

/* ---------------- 卡片 ---------------- */
.card {
  background: var(--card);
  border-radius: var(--r-lg);
  box-shadow: var(--sh-sm), inset 0 0 0 1px var(--line-soft);
  padding: var(--space-5);
}

.chart-card {
  margin-top: var(--space-4);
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
  font-weight: 650;
  color: var(--ink-900);
  letter-spacing: 0.01em;
}

.card-sub {
  font-size: 11.5px;
  color: var(--ink-400);
  font-variant-numeric: tabular-nums;
}

.card-sub .dot {
  margin: 0 5px;
}

/* 图表 */
.chart {
  margin-top: var(--space-2);
}

.chart svg {
  width: 100%;
  height: 190px;
  display: block;
  /* 必须是 hidden：柱子按 user unit 计算，一旦量超出 viewBox，
     overflow:visible 会让它画到 card-head 的标题上（实测截图里「营业额趋势」被柱子压住）。
     裁掉超界部分是正确行为——留白由 PAD_T 保证。 */
  overflow: hidden;
}

.grid {
  stroke: var(--line-soft);
  stroke-width: 1;
  stroke-dasharray: 3 4;
  vector-effect: non-scaling-stroke;
}

/* 不做入场动画：SVG transform 动画一旦被挂起（后台页签 / 省电 / 截图）
   会把柱子停在 scaleY(0)，整张图变空白 —— 数据图必须无条件可读。 */
.bar {
  fill: var(--ink-300);
  transform: none;
  transition: fill var(--dur-1) var(--ease-out-quart);
}

.bar:hover {
  fill: var(--ink-600);
}

/* 今天那根用朱橙：一眼知道"最后这根是现在" */
.bar.is-today {
  fill: var(--ember-500);
}

.bar.is-today:hover {
  fill: var(--ember-600);
}

/* 0 元的那天留一条细线，而不是彻底消失 —— 否则那个日期看起来像漏了数据 */
.bar.is-zero {
  fill: var(--line-strong);
}

.axis {
  display: flex;
  justify-content: space-between;
  gap: 0;
  margin-top: 6px;
  padding: 0 2px;
}

.axis-label {
  flex: 1;
  text-align: center;
  font-size: 10px;
  color: var(--ink-400);
  font-variant-numeric: tabular-nums;
}

.axis-label.is-muted {
  color: transparent;
}

/* 双栏 */
.grid-2 {
  display: grid;
  grid-template-columns: minmax(0, 1.15fr) minmax(0, 1fr);
  gap: var(--space-4);
  margin-top: var(--space-4);
}

/* 套餐榜：单独一整行，视觉上明确「这是另一类东西」 */
.card-setmeal {
  margin-top: var(--space-4);
}

/* 行内的小标签：一眼区分「这是套餐不是单品」 */
.tag-setmeal {
  display: inline-block;
  margin-left: 5px;
  padding: 0 5px;
  border-radius: var(--r-full);
  background: var(--ember-050);
  color: var(--ember-700);
  font-size: 9.5px;
  font-style: normal;
  letter-spacing: 0.04em;
  vertical-align: 1px;
}

/* 排行 */
.rank {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.rank-row {
  display: grid;
  grid-template-columns: 18px minmax(0, 88px) minmax(0, 1fr) 46px 62px;
  align-items: center;
  gap: 10px;
  animation: row-in var(--duration-slow) var(--ease-smooth-out) both;
  animation-delay: calc(var(--i) * 40ms);
}

/* 套餐榜：独占一整行、内容更少，名字列给宽一点。
   菜品榜挤在双栏里所以只有 88px，套餐名带「套餐」标签在那个宽度必然截断
   （实测「单人工作餐 ...」被切掉）。 */
.card-setmeal .rank-row {
  grid-template-columns: 18px minmax(0, 180px) minmax(0, 1fr) 46px 62px;
}

@keyframes row-in {
  from { opacity: 0; transform: translateY(4px); }
  to { opacity: 1; transform: translateY(0); }
}

.rank-no {
  font-family: var(--font-serif);
  font-size: 12px;
  color: var(--ink-300);
  text-align: center;
}

.rank-no.is-top {
  color: var(--ember-600);
}

.rank-name {
  font-size: 12.5px;
  color: var(--ink-800);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.rank-bar {
  height: 6px;
  border-radius: var(--r-full);
  background: var(--surface-2);
  overflow: hidden;
}

.rank-fill {
  display: block;
  height: 100%;
  border-radius: var(--r-full);
  background: linear-gradient(90deg, var(--ember-400), var(--ember-600));
  /* 横向生长动效在 styles/motion.css 的 .ys-hbar 里定义。
     这里只补 transform-origin，保证宽高变化时缩放锚点正确。 */
  transform-origin: left center;
}

.rank-num {
  font-size: 12px;
  color: var(--ink-700);
  text-align: right;
  font-variant-numeric: tabular-nums;
}

.rank-num em {
  font-style: normal;
  font-size: 10px;
  color: var(--ink-400);
  margin-left: 1px;
}

.rank-amount {
  font-family: var(--font-serif);
  font-size: 12.5px;
  color: var(--ink-600);
  text-align: right;
  font-variant-numeric: tabular-nums;
}

/* 分类占比 */
.share-bar {
  display: flex;
  height: 12px;
  border-radius: var(--r-full);
  overflow: hidden;
  background: var(--surface-2);
}

.share-seg {
  height: 100%;
  transition: width var(--duration-slow) var(--ease-smooth-out);
}

.share-seg.tone-0,
.dot-mark.tone-0 { background: var(--ember-500); }
.share-seg.tone-1,
.dot-mark.tone-1 { background: var(--ember-300, #e8a08c); }
.share-seg.tone-2,
.dot-mark.tone-2 { background: var(--ink-700); }
.share-seg.tone-3,
.dot-mark.tone-3 { background: var(--ink-400); }
.share-seg.tone-4,
.dot-mark.tone-4 { background: var(--line-strong); }

.legend {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-top: var(--space-4);
}

.legend-item {
  display: grid;
  grid-template-columns: 8px minmax(0, 1fr) 48px 54px;
  align-items: center;
  gap: 8px;
  font-size: 12px;
}

.dot-mark {
  width: 8px;
  height: 8px;
  border-radius: 2px;
}

.legend-name {
  color: var(--ink-700);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.legend-num {
  color: var(--ink-600);
  text-align: right;
  font-variant-numeric: tabular-nums;
}

.legend-qty {
  color: var(--ink-400);
  text-align: right;
  font-size: 11px;
  font-variant-numeric: tabular-nums;
}

.empty-line {
  padding: var(--space-5) 0;
  text-align: center;
  font-size: 12px;
  color: var(--ink-300);
}

.foot-note {
  margin-top: var(--space-4);
  font-size: 11px;
  color: var(--ink-400);
  text-align: center;
}

/* ---------------- 窄屏 ---------------- */
@media (max-width: 1040px) {
  .hero {
    flex-direction: column;
    align-items: stretch;
    gap: var(--space-5);
  }

  .hero-metrics {
    justify-content: space-between;
  }

  .metric {
    padding: 0 var(--space-4) 0 0;
    border-left: 0;
  }

  .grid-2 {
    grid-template-columns: minmax(0, 1fr);
  }
}

@media (max-width: 860px) {
  .page {
    padding: var(--space-4);
  }
}

@media (max-width: 640px) {
  .page {
    padding-bottom: 88px;
  }

  .chart svg {
    height: 150px;
  }

  .rank-row {
    grid-template-columns: 16px minmax(0, 1fr) 44px 56px;
  }

  .rank-bar {
    display: none;
  }

  .metric-value {
    font-size: 18px;
  }
}
</style>
