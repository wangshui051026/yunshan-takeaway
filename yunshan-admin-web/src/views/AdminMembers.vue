<template>
  <AppShell active="members">
    <div class="page">
      <!-- 深色数据带 -->
      <header class="hero">
        <span class="hero-glow" aria-hidden="true"></span>
        <span class="hero-lines" aria-hidden="true"></span>

        <div class="hero-head">
          <div class="hero-lead">
            <p class="hero-eyebrow">会员体系</p>
            <h1>谁在常来，谁快走了</h1>
            <p class="hero-meta">{{ today }}　·　按累计积分分档</p>
          </div>

          <div class="hero-actions">
            <button class="btn hero-btn btn-sm" type="button" :disabled="loading" @click="load">
              {{ loading ? '刷新中' : '立即刷新' }}
            </button>
            <button class="btn hero-btn btn-sm" type="button" @click="recalc">
              重算等级
            </button>
          </div>
        </div>

        <dl v-if="stats" class="metrics">
          <div v-for="card in kpis" :key="card.key" class="metric">
            <dt class="metric-label">{{ card.label }}</dt>
            <dd class="metric-value tnum" :class="card.tone">{{ card.value }}</dd>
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

      <!-- 等级分布 -->
      <section class="card">
        <div class="card-head">
          <h2>等级分布</h2>
          <p class="card-sub">每一档的会员人数与占比，柱子高度按人数等比</p>
        </div>

        <div v-if="levels.length" class="level-bars">
          <div v-for="lv in levels" :key="lv.level" class="level-row">
            <span class="level-name">
              <span class="level-dot" :style="{ background: lv.color }" aria-hidden="true"></span>
              {{ lv.name }}
            </span>
            <div class="level-track">
              <span
                class="level-fill"
                :style="{ width: lv.percent + '%', background: lv.color }"
                :aria-label="lv.name + ' 占 ' + lv.percent + '%'"
              ></span>
            </div>
            <span class="level-num tnum">{{ lv.count }}</span>
            <span class="level-pct tnum">{{ lv.percent }}%</span>
            <span class="level-rule">满 {{ lv.minPoints }} 分 · {{ lv.discountText }}</span>
          </div>
        </div>
        <p v-else class="empty-sm">还没有会员数据</p>
      </section>

      <!-- 积分调整 -->
      <section class="card">
        <div class="card-head">
          <h2>手工调整积分</h2>
          <p class="card-sub">运营补偿、活动赠送用。会落一条流水，可追溯</p>
        </div>

        <form class="adjust-form" @submit.prevent="submitAdjust">
          <label class="field">
            <span class="field-label">用户 ID</span>
            <input v-model.number="form.userId" class="input" type="number" min="1" placeholder="如 1" />
          </label>
          <label class="field">
            <span class="field-label">调整值</span>
            <input v-model.number="form.delta" class="input" type="number" placeholder="正数加分，负数扣分" />
          </label>
          <label class="field field-wide">
            <span class="field-label">原因</span>
            <input v-model.trim="form.reason" class="input" type="text" placeholder="必填，会记进流水" />
          </label>
          <button class="btn" type="submit" :disabled="submitting">
            {{ submitting ? '提交中' : '提交调整' }}
          </button>
        </form>
        <p v-if="adjustMsg" class="form-msg" :class="adjustOk ? 'is-ok' : 'is-bad'">{{ adjustMsg }}</p>
      </section>

      <!-- 等级规则（只读） -->
      <section class="card">
        <div class="card-head">
          <h2>等级规则</h2>
          <p class="card-sub">门槛与折扣由商家在会员页配置，这里只做展示与重算</p>
        </div>

        <table class="table">
          <thead>
            <tr>
              <th>档位</th>
              <th>名称</th>
              <th class="num">累计积分门槛</th>
              <th class="num">积分倍率</th>
              <th class="num">折扣</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="r in rules" :key="r.id">
              <td class="tnum">{{ r.level }}</td>
              <td>{{ r.name }}</td>
              <td class="num tnum">{{ r.minPoints }}</td>
              <td class="num tnum">×{{ r.pointsRate }}</td>
              <td class="num tnum">{{ rateText(r.discountRate) }}</td>
            </tr>
          </tbody>
        </table>
        <p v-if="!rules.length && !loading" class="empty-sm">还没有配置等级规则</p>
      </section>

      <p v-if="error" class="page-error" role="alert">{{ error }}</p>
    </div>
  </AppShell>
</template>

<script>
import AppShell from '../components/AppShell.vue'
import { getMemberStats, adjustPoints, getMemberLevels, recalcMemberLevels } from '../api/admin'

/** 五档配色：从冷到暖，与「越往上越值钱」的直觉一致。 */
const LEVEL_COLORS = ['#8c8175', '#7d9a8b', '#c8a24a', '#c07a3e', '#a32d20']

export default {
  name: 'AdminMembers',
  components: { AppShell },

  data () {
    return {
      loading: false,
      submitting: false,
      stats: null,
      rules: [],
      error: '',
      adjustMsg: '',
      adjustOk: true,
      form: { userId: null, delta: null, reason: '' },
      today: new Date().toLocaleDateString('zh-CN')
    }
  },

  computed: {
    /** 把后端返回的各档人数摊平成可画的数组，顺带算百分比。 */
    levels () {
      const byLevel = (this.stats && this.stats.levelDistribution) || []
      const total = byLevel.reduce((s, x) => s + (x.memberCount || 0), 0)
      const ruleMap = {}
      this.rules.forEach(r => { ruleMap[r.level] = r })

      return byLevel.map((x, i) => {
        const rule = ruleMap[x.level] || {}
        const count = x.memberCount || 0
        return {
          level: x.level,
          name: x.levelName || rule.name || ('L' + x.level),
          count,
          // 百分比按最大人数归一，柱子才有对比度；空数据时给 0 而不是 NaN
          percent: total > 0 ? Math.round((count / total) * 100) : 0,
          color: LEVEL_COLORS[i % LEVEL_COLORS.length],
          minPoints: rule.minPoints == null ? '-' : rule.minPoints,
          discountText: this.rateText(rule.discountRate)
        }
      })
    },

    kpis () {
      const s = this.stats || {}
      // 字段名全部从 AdminMemberStatsVO 抄，不凭语义猜。
      // （W12 验收时就是靠猜字段名，写了 totalMembers/activeThisMonth，
      //   而后端是 memberCount/pointsBalance —— 页面全是 0，编译和测试都发现不了。）
      return [
        { key: 'total', label: '会员总数', value: s.memberCount || 0, foot: '有过积分记录的用户', tone: '' },
        { key: 'balance', label: '积分余额', value: this.formatNum(s.pointsBalance), foot: '当前所有会员余额之和', tone: '' },
        { key: 'earned', label: '累计发放', value: this.formatNum(s.pointsEarned), foot: '含下单获得与手工调整', tone: 'good' },
        { key: 'consumed', label: '累计消耗', value: this.formatNum(s.pointsConsumed), foot: '抵扣与兑换用掉的', tone: '' }
      ]
    }
  },

  mounted () {
    this.load()
  },

  methods: {
    formatNum (n) {
      const v = Number(n || 0)
      return v >= 10000 ? (v / 10000).toFixed(1) + ' 万' : String(v)
    },

    /** 0.92 → 「92 折」，1.0 → 「不打折」。与商家端保持一致的说法。 */
    rateText (rate) {
      if (rate == null) return '-'
      const r = Number(rate)
      if (r >= 1) return '不打折'
      return (r * 100).toFixed(0) + ' 折'
    },

    load () {
      this.loading = true
      this.error = ''
      Promise.all([getMemberStats(), getMemberLevels()])
        .then(([stats, rules]) => {
          this.stats = stats || null
          this.rules = Array.isArray(rules) ? rules : []
        })
        .catch(e => {
          this.error = (e && e.message) || '加载失败，请稍后重试'
        })
        .finally(() => { this.loading = false })
    },

    submitAdjust () {
      this.adjustMsg = ''
      if (!this.form.userId || !this.form.delta) {
        this.adjustOk = false
        this.adjustMsg = '用户 ID 和调整值都要填'
        return
      }
      if (!this.form.reason) {
        this.adjustOk = false
        this.adjustMsg = '原因必填 —— 这条会进流水，将来要能查是谁为什么调的'
        return
      }

      this.submitting = true
      adjustPoints(this.form.userId, this.form.delta, this.form.reason)
        .then(() => {
          this.adjustOk = true
          this.adjustMsg = '已调整。积分到账后该用户的等级会在下次重算时更新'
          this.form.delta = null
          this.form.reason = ''
          this.load()
        })
        .catch(e => {
          this.adjustOk = false
          this.adjustMsg = (e && e.message) || '调整失败'
        })
        .finally(() => { this.submitting = false })
    },

    recalc () {
      recalcMemberLevels()
        .then(n => {
          this.adjustOk = true
          this.adjustMsg = '已重算，处理了 ' + (n == null ? '若干' : n) + ' 位会员'
          this.load()
        })
        .catch(e => {
          this.adjustOk = false
          this.adjustMsg = (e && e.message) || '重算失败'
        })
    }
  }
}
</script>

<style scoped>
.page { padding: 0 0 48px; }

/* ---------- 深色数据带（与 Overview 同一套） ---------- */
.hero {
  position: relative;
  margin: 24px 32px 20px;
  padding: 28px 32px 24px;
  border-radius: 18px;
  background: linear-gradient(135deg, #1b1712 0%, #2a2219 55%, #3a2b1c 100%);
  color: #f6f1e8;
  overflow: hidden;
}
.hero-glow {
  position: absolute;
  inset: -40% -20% auto auto;
  width: 420px;
  height: 420px;
  background: radial-gradient(circle, rgba(200, 69, 43, 0.35), transparent 65%);
  pointer-events: none;
}
.hero-lines {
  position: absolute;
  inset: 0;
  background-image: repeating-linear-gradient(
    115deg, rgba(255, 255, 255, 0.03) 0 1px, transparent 1px 18px
  );
  pointer-events: none;
}
.hero-head {
  position: relative;
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 24px;
}
.hero-eyebrow {
  margin: 0 0 6px;
  font-size: 11.5px;
  letter-spacing: 0.12em;
  color: rgba(246, 241, 232, 0.58);
}
.hero h1 {
  margin: 0;
  font-size: 25px;
  font-weight: 650;
  letter-spacing: -0.01em;
}
.hero-meta {
  margin: 8px 0 0;
  font-size: 12.5px;
  color: rgba(246, 241, 232, 0.6);
}
.hero-actions { display: flex; gap: 8px; flex-shrink: 0; }
.hero-btn {
  background: rgba(255, 255, 255, 0.1);
  border: 1px solid rgba(255, 255, 255, 0.16);
  color: #f6f1e8;
}
.hero-btn:hover:not(:disabled) { background: rgba(255, 255, 255, 0.18); }

.metrics {
  position: relative;
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 1px;
  margin: 24px 0 0;
  background: rgba(255, 255, 255, 0.09);
  border-radius: 12px;
  overflow: hidden;
}
.metric {
  padding: 16px 18px;
  background: rgba(20, 16, 12, 0.55);
}
.metric-label { font-size: 11.5px; color: rgba(246, 241, 232, 0.55); }
.metric-value {
  margin: 6px 0 0;
  font-size: 26px;
  font-weight: 650;
  line-height: 1.1;
}
.metric-value.good { color: #8fd4a8; }
.metric-foot {
  margin: 6px 0 0;
  font-size: 11px;
  color: rgba(246, 241, 232, 0.45);
}
.metrics-sk .metric { background: rgba(20, 16, 12, 0.5); }

/* ---------- 卡片 ---------- */
.card {
  margin: 0 32px 18px;
  padding: 22px 24px;
  background: #fff;
  border-radius: 16px;
  box-shadow: 0 6px 20px -14px rgba(20, 17, 14, 0.28), inset 0 0 0 1px #efe8dd;
}
.card-head { margin-bottom: 18px; }
.card-head h2 { margin: 0; font-size: 15.5px; font-weight: 650; }
.card-sub { margin: 5px 0 0; font-size: 12px; color: #8c8175; }

/* ---------- 等级条 ---------- */
.level-bars { display: flex; flex-direction: column; gap: 12px; }
.level-row {
  display: grid;
  grid-template-columns: 110px 1fr 56px 52px 150px;
  align-items: center;
  gap: 12px;
  font-size: 13px;
}
.level-name { display: flex; align-items: center; gap: 7px; color: #3a332c; }
.level-dot { width: 8px; height: 8px; border-radius: 50%; flex-shrink: 0; }
.level-track {
  height: 8px;
  border-radius: 99px;
  background: #f3ede4;
  overflow: hidden;
}
.level-fill {
  display: block;
  height: 100%;
  border-radius: 99px;
  transition: width 400ms cubic-bezier(0.22, 1, 0.36, 1);
}
.level-num { text-align: right; font-weight: 600; color: #241f1a; }
.level-pct { text-align: right; color: #8c8175; font-size: 12px; }
.level-rule { color: #8c8175; font-size: 11.5px; }

/* ---------- 表单 ---------- */
.adjust-form {
  display: grid;
  grid-template-columns: 140px 160px 1fr auto;
  gap: 12px;
  align-items: end;
}
.field { display: flex; flex-direction: column; gap: 6px; }
.field-label { font-size: 11.5px; color: #8c8175; }
.input {
  height: 36px;
  padding: 0 12px;
  border: 1px solid #e8ded0;
  border-radius: 9px;
  font-size: 13px;
  color: #241f1a;
  background: #fdfbf8;
  transition: border-color 150ms ease, box-shadow 150ms ease;
}
.input:focus {
  outline: none;
  border-color: #c8452b;
  box-shadow: 0 0 0 3px rgba(200, 69, 43, 0.1);
}
.form-msg { margin: 12px 0 0; font-size: 12.5px; }
.form-msg.is-ok { color: #2f7d4f; }
.form-msg.is-bad { color: #a32d20; }

/* ---------- 表格 ---------- */
.table { width: 100%; border-collapse: collapse; font-size: 13px; }
.table th {
  padding: 10px 12px;
  text-align: left;
  font-weight: 600;
  font-size: 11.5px;
  color: #8c8175;
  background: #faf7f2;
  border-bottom: 1px solid #efe8dd;
}
.table th.num, .table td.num { text-align: right; }
.table td { padding: 11px 12px; border-bottom: 1px solid #f6f1e8; color: #3a332c; }

.empty-sm { margin: 0; padding: 20px 0; text-align: center; color: #b4a99b; font-size: 13px; }
.page-error {
  margin: 0 32px;
  padding: 12px 16px;
  border-radius: 10px;
  background: #fdf0ec;
  color: #a32d20;
  font-size: 13px;
}
.sk { border-radius: 5px; background: linear-gradient(90deg, #f3ede4, #fdfbf8, #f3ede4); background-size: 200% 100%; animation: skm 1.4s infinite; }
.sk-label { width: 56%; height: 9px; }
.sk-value { width: 70%; height: 20px; margin-top: 8px; }
.sk-foot { width: 50%; height: 8px; margin-top: 8px; }
@keyframes skm { 0% { background-position: 0% 0; } 100% { background-position: 200% 0; } }

.tnum { font-variant-numeric: tabular-nums; }

@media (max-width: 1100px) {
  .metrics { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .adjust-form { grid-template-columns: 1fr 1fr; }
  .field-wide { grid-column: span 2; }
  .level-row { grid-template-columns: 90px 1fr 48px 44px; }
  .level-rule { display: none; }
}
</style>
