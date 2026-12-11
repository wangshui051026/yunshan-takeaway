<template>
  <AppShell active="monitor">
    <div class="page">
      <header class="hero">
        <span class="hero-glow" aria-hidden="true"></span>
        <span class="hero-lines" aria-hidden="true"></span>

        <div class="hero-head">
          <div class="hero-lead">
            <p class="hero-eyebrow">运营监控</p>
            <h1>店里此刻，哪里在堵</h1>
            <p class="hero-meta">{{ now }}　·　配送 / 库存 / 收款三条线</p>
          </div>

          <div class="hero-actions">
            <button class="btn hero-btn btn-sm" type="button" :disabled="loading" @click="load">
              {{ loading ? '刷新中' : '刷新' }}
            </button>
          </div>
        </div>

        <dl class="metrics">
          <div v-for="card in kpis" :key="card.key" class="metric">
            <dt class="metric-label">{{ card.label }}</dt>
            <dd class="metric-value tnum" :class="card.tone">{{ card.value }}</dd>
            <p class="metric-foot">{{ card.foot }}</p>
          </div>
        </dl>
      </header>

      <div class="grid">
        <!-- 运力 -->
        <section class="card">
          <div class="card-head">
            <h2>运力</h2>
            <p class="card-sub">待派单越多，顾客等得越久</p>
          </div>

          <div v-if="delivery" class="kv-list">
            <div class="kv">
              <span class="kv-k">在线骑手</span>
              <span class="kv-v tnum">{{ delivery.riderOnline }}<em>/{{ delivery.riderTotal }}</em></span>
            </div>
            <div class="kv">
              <span class="kv-k">空闲可接</span>
              <span class="kv-v tnum">{{ delivery.riderIdle }}</span>
            </div>
            <div class="kv" :class="{ 'is-warn': delivery.pendingCount > 0 }">
              <span class="kv-k">待派单</span>
              <span class="kv-v tnum">{{ delivery.pendingCount }}</span>
            </div>
            <div class="kv" :class="{ 'is-bad': delivery.oldestPendingMinutes >= 5 }">
              <span class="kv-k">最久等待</span>
              <span class="kv-v tnum">{{ delivery.oldestPendingMinutes }}<em>分钟</em></span>
            </div>
            <div class="kv">
              <span class="kv-k">今日送达</span>
              <span class="kv-v tnum">{{ delivery.todayDone }}</span>
            </div>
            <div class="kv">
              <span class="kv-k">平均时长</span>
              <span class="kv-v tnum">{{ delivery.avgMinutes }}<em>分钟</em></span>
            </div>
          </div>
          <p v-else class="empty-sm">暂无配送数据</p>

          <!-- 骑手排行 -->
          <div v-if="riders.length" class="sub-block">
            <p class="sub-title">今日单量 Top</p>
            <div v-for="(r, i) in riders" :key="r.riderId" class="rank-row">
              <span class="rank-no">{{ i + 1 }}</span>
              <span class="rank-name">{{ r.riderName }}</span>
              <span class="rank-val tnum">{{ r.doneCount }} 单</span>
            </div>
          </div>
        </section>

        <!-- 库存 -->
        <section class="card">
          <div class="card-head">
            <h2>今日库存</h2>
            <p class="card-sub">沽清与低库存会直接影响成单</p>
          </div>

          <div v-if="stock" class="kv-list">
            <div class="kv">
              <span class="kv-k">在售菜品</span>
              <span class="kv-v tnum">{{ stock.onSaleCount }}</span>
            </div>
            <div class="kv" :class="{ 'is-bad': stock.soldoutCount > 0 }">
              <span class="kv-k">已沽清</span>
              <span class="kv-v tnum">{{ stock.soldoutCount }}</span>
            </div>
            <div class="kv" :class="{ 'is-warn': stock.lowStockCount > 0 }">
              <span class="kv-k">低库存</span>
              <span class="kv-v tnum">{{ stock.lowStockCount }}</span>
            </div>
            <div class="kv">
              <span class="kv-k">今日总销量</span>
              <span class="kv-v tnum">{{ stock.totalSold }}</span>
            </div>
          </div>
          <p v-else class="empty-sm">暂无库存数据</p>
        </section>

        <!-- 收款 -->
        <section class="card">
          <div class="card-head">
            <h2>今日收款</h2>
            <p class="card-sub">口径：已支付订单金额之和，退款单列</p>
          </div>

          <div v-if="finance" class="money-block">
            <p class="money-label">净收入</p>
            <p class="money-value tnum">¥{{ fmt(finance.netAmount) }}</p>
            <div class="money-split">
              <span>收款 ¥{{ fmt(finance.grossAmount) }}</span>
              <span class="money-minus">− 退款 ¥{{ fmt(finance.refundAmount) }}</span>
            </div>
          </div>
          <p v-else class="empty-sm">暂无财务数据</p>
        </section>

        <!-- 待处理 -->
        <section class="card">
          <div class="card-head">
            <h2>需要人管的</h2>
            <p class="card-sub">按紧急程度排，红的需要立刻处理</p>
          </div>

          <ul v-if="alerts.length" class="alert-list">
            <li v-for="(a, i) in alerts" :key="i" class="alert" :class="'is-' + a.level">
              <span class="alert-dot" aria-hidden="true"></span>
              <span class="alert-text">{{ a.text }}</span>
            </li>
          </ul>
          <p v-else class="empty-sm">没有需要处理的事</p>
        </section>
      </div>

      <p v-if="error" class="page-error" role="alert">{{ error }}</p>
    </div>
  </AppShell>
</template>

<script>
import AppShell from '../components/AppShell.vue'
import http from '../api/request'

export default {
  name: 'AdminMonitor',
  components: { AppShell },

  data () {
    return {
      loading: false,
      error: '',
      delivery: null,
      stock: null,
      finance: null,
      riders: [],
      now: ''
    }
  },

  computed: {
    kpis () {
      const d = this.delivery || {}
      const s = this.stock || {}
      const f = this.finance || {}
      return [
        {
          key: 'pending',
          label: '待派单',
          value: d.pendingCount == null ? '—' : d.pendingCount,
          foot: d.pendingCount > 0 ? '有单还没派出去' : '运力跟得上',
          tone: d.pendingCount > 0 ? 'warn' : 'good'
        },
        {
          key: 'idle',
          label: '空闲骑手',
          value: d.riderIdle == null ? '—' : d.riderIdle,
          foot: '可立刻接单的人数',
          tone: ''
        },
        {
          key: 'soldout',
          label: '沽清菜品',
          value: s.soldoutCount == null ? '—' : s.soldoutCount,
          foot: s.soldoutCount > 0 ? '顾客看不到这些菜' : '全部在售',
          tone: s.soldoutCount > 0 ? 'bad' : 'good'
        },
        {
          key: 'net',
          label: '今日净收入',
          value: f.netAmount == null ? '—' : '¥' + this.fmt(f.netAmount),
          foot: '收款减退款',
          tone: ''
        }
      ]
    },

    /**
     * 把三块数据里「不对劲」的地方挑出来，按严重程度排序。
     *
     * 为什么要有这块：运营盯着三个数字看不出该干什么。这里直接把
     * 「现在该做什么」列出来 —— 待派单积压、菜沽清、低库存、
     * 有超时的单，每条都能立刻行动。
     */
    alerts () {
      const out = []
      const d = this.delivery || {}
      const s = this.stock || {}

      if (d.pendingCount > 0) {
        const mins = d.oldestPendingMinutes || 0
        out.push({
          level: mins >= 10 ? 'bad' : (mins >= 5 ? 'warn' : 'info'),
          text: d.pendingCount + ' 单待派，最久的等了 ' + mins + ' 分钟'
        })
      }
      if (d.riderOnline === 0 && d.pendingCount > 0) {
        out.push({ level: 'bad', text: '没有在线骑手，待派单会一直积压' })
      }
      if (s.soldoutCount > 0) {
        out.push({ level: 'warn', text: s.soldoutCount + ' 道菜已沽清，顾客端看不到' })
      }
      if (s.lowStockCount > 0) {
        out.push({ level: 'warn', text: s.lowStockCount + ' 道菜库存不足 10 份' })
      }
      if (d.riderTotal > 0 && d.riderOnline === d.riderTotal && d.riderTotal <= 2) {
        out.push({ level: 'info', text: '骑手只有 ' + d.riderTotal + ' 人，高峰期会吃紧' })
      }
      return out
    }
  },

  mounted () {
    this.now = new Date().toLocaleString('zh-CN', { hour12: false })
    this.load()
  },

  methods: {
    fmt (n) {
      const v = Number(n == null ? 0 : n)
      return v.toFixed(2)
    },

    load () {
      this.loading = true
      this.error = ''
      this.now = new Date().toLocaleString('zh-CN', { hour12: false })

      // 三个请求并行；任何一个失败不影响另外两个显示 ——
      // 运营页最怕「因为库存接口挂了整页空白」，那时候恰恰最需要看到配送数据
      const tasks = [
        http.get('/admin/delivery/overview').then(d => { this.delivery = d }).catch(() => { this.delivery = null }),
        http.get('/admin/stock/overview').then(d => { this.stock = d }).catch(() => { this.stock = null }),
        http.get('/admin/finance/dashboard').then(d => {
          // dashboard 返回 today/week/month 三段，监控页只关心今天
          this.finance = (d && d.today) || d || null
        }).catch(() => { this.finance = null }),
        http.get('/admin/delivery/rider/rank').then(list => {
          this.riders = (Array.isArray(list) ? list : []).slice(0, 5)
        }).catch(() => { this.riders = [] })
      ]

      Promise.all(tasks)
        .then(() => {
          if (!this.delivery && !this.stock && !this.finance) {
            this.error = '三条线都没拿到数据，检查后端是否在运行'
          }
        })
        .finally(() => { this.loading = false })
    }
  }
}
</script>

<style scoped>
.page { padding: 0 0 48px; }

.hero {
  position: relative;
  margin: 24px 32px 20px;
  padding: 28px 32px 24px;
  border-radius: 18px;
  background: linear-gradient(135deg, #14120f 0%, #241d15 55%, #33251a 100%);
  color: #f6f1e8;
  overflow: hidden;
}
.hero-glow {
  position: absolute;
  inset: -40% -20% auto auto;
  width: 420px; height: 420px;
  background: radial-gradient(circle, rgba(143, 212, 168, 0.22), transparent 65%);
  pointer-events: none;
}
.hero-lines {
  position: absolute; inset: 0;
  background-image: repeating-linear-gradient(115deg, rgba(255,255,255,0.03) 0 1px, transparent 1px 18px);
  pointer-events: none;
}
.hero-head { position: relative; display: flex; align-items: flex-start; justify-content: space-between; gap: 24px; }
.hero-eyebrow { margin: 0 0 6px; font-size: 11.5px; letter-spacing: 0.12em; color: rgba(246,241,232,0.58); }
.hero h1 { margin: 0; font-size: 25px; font-weight: 650; letter-spacing: -0.01em; }
.hero-meta { margin: 8px 0 0; font-size: 12.5px; color: rgba(246,241,232,0.6); }
.hero-btn { background: rgba(255,255,255,0.1); border: 1px solid rgba(255,255,255,0.16); color: #f6f1e8; }
.hero-btn:hover:not(:disabled) { background: rgba(255,255,255,0.18); }

.metrics {
  position: relative; display: grid; grid-template-columns: repeat(4, minmax(0,1fr));
  gap: 1px; margin: 24px 0 0; background: rgba(255,255,255,0.09);
  border-radius: 12px; overflow: hidden;
}
.metric { padding: 16px 18px; background: rgba(16,13,10,0.6); }
.metric-label { font-size: 11.5px; color: rgba(246,241,232,0.55); }
.metric-value { margin: 6px 0 0; font-size: 26px; font-weight: 650; line-height: 1.1; }
.metric-value.good { color: #8fd4a8; }
.metric-value.warn { color: #e8c47a; }
.metric-value.bad { color: #e88b7a; }
.metric-foot { margin: 6px 0 0; font-size: 11px; color: rgba(246,241,232,0.45); }

.grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0,1fr));
  gap: 18px;
  padding: 0 32px;
}
.card {
  padding: 22px 24px;
  background: #fff;
  border-radius: 16px;
  box-shadow: 0 6px 20px -14px rgba(20,17,14,0.28), inset 0 0 0 1px #efe8dd;
}
.card-head { margin-bottom: 16px; }
.card-head h2 { margin: 0; font-size: 15.5px; font-weight: 650; }
.card-sub { margin: 5px 0 0; font-size: 12px; color: #8c8175; }

.kv-list { display: flex; flex-direction: column; gap: 1px; background: #f6f1e8; border-radius: 10px; overflow: hidden; }
.kv {
  display: flex; align-items: center; justify-content: space-between;
  padding: 10px 14px; background: #fff; font-size: 13px;
}
.kv.is-warn { background: #fdf8ec; }
.kv.is-bad { background: #fdf0ec; }
.kv-k { color: #6e6459; font-size: 12.5px; }
.kv-v { font-weight: 600; color: #241f1a; font-size: 15px; }
.kv-v em { font-style: normal; font-size: 11px; color: #8c8175; margin-left: 2px; }

.sub-block { margin-top: 18px; }
.sub-title { margin: 0 0 8px; font-size: 11.5px; color: #8c8175; letter-spacing: 0.04em; }
.rank-row { display: flex; align-items: center; gap: 10px; padding: 6px 0; font-size: 13px; }
.rank-no {
  width: 18px; height: 18px; line-height: 18px; text-align: center;
  border-radius: 5px; background: #f3ede4; color: #8c8175; font-size: 11px; flex-shrink: 0;
}
.rank-name { flex: 1; color: #3a332c; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.rank-val { color: #241f1a; font-weight: 600; font-size: 12.5px; }

.money-block { padding: 6px 0; }
.money-label { margin: 0; font-size: 11.5px; color: #8c8175; }
.money-value { margin: 4px 0 0; font-size: 34px; font-weight: 650; color: #241f1a; letter-spacing: -0.02em; }
.money-split { display: flex; gap: 16px; margin-top: 10px; font-size: 12px; color: #6e6459; }
.money-minus { color: #a32d20; }

.alert-list { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: 8px; }
.alert {
  display: flex; align-items: flex-start; gap: 9px;
  padding: 10px 12px; border-radius: 9px; font-size: 12.5px;
}
.alert.is-info { background: #eef4f8; color: #2f5d7d; }
.alert.is-warn { background: #fdf8ec; color: #8a6420; }
.alert.is-bad { background: #fdf0ec; color: #a32d20; }
.alert-dot { width: 6px; height: 6px; border-radius: 50%; margin-top: 5px; background: currentColor; flex-shrink: 0; }
.alert-text { flex: 1; line-height: 1.5; }

.empty-sm { margin: 0; padding: 20px 0; text-align: center; color: #b4a99b; font-size: 13px; }
.page-error {
  margin: 18px 32px 0; padding: 12px 16px; border-radius: 10px;
  background: #fdf0ec; color: #a32d20; font-size: 13px;
}
.tnum { font-variant-numeric: tabular-nums; }

@media (max-width: 1100px) {
  .metrics { grid-template-columns: repeat(2, minmax(0,1fr)); }
  .grid { grid-template-columns: 1fr; }
}
</style>
