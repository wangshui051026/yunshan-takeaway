<template>
  <AppShell active="logs">
    <div class="page">
      <header class="hero">
        <span class="aura" aria-hidden="true"></span>

        <div class="hero-lead">
          <p class="eyebrow">操作日志</p>
          <div class="hero-num-row">
            <span class="hero-num">{{ summary.lastDay || 0 }}</span>
            <div class="hero-num-side">
              <span class="hero-unit">条 · 近 24 小时</span>
              <span class="hero-sub">
                累计 {{ total }} 条<span class="dot">·</span>含登录失败与权限外操作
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
            <input v-model="keyword" type="search" placeholder="搜操作内容 / 操作人" @keyup.enter="reload" />
          </label>
          <button class="btn-ghost" type="button" :disabled="loading" @click="reload">
            {{ loading ? '查询中…' : '查询' }}
          </button>
        </div>
      </header>

      <div class="toolbar">
        <div class="chips" role="tablist" aria-label="按模块筛选">
          <button
            type="button"
            class="chip"
            :class="{ 'is-active': !module }"
            @click="pickModule('')"
          >全部</button>
          <button
            v-for="m in modules"
            :key="m"
            type="button"
            class="chip"
            :class="{ 'is-active': module === m }"
            @click="pickModule(m)"
          >{{ m }}</button>
        </div>

        <!-- W6 来源筛选：后台 admin 与商家员工共用一张表，id 空间不同，必须能拆开看 -->
        <div class="source-group" role="group" aria-label="按来源筛选">
          <button
            v-for="s in sources"
            :key="s.value"
            type="button"
            class="source-btn"
            :class="{ 'is-on': source === s.value }"
            @click="pickSource(s.value)"
          >{{ s.label }}</button>
        </div>

        <span class="count">共 <strong class="tnum">{{ total }}</strong> 条</span>
      </div>

      <section class="board" aria-label="日志列表">
        <div class="board-head">
          <span class="col-time">时间</span>
          <span class="col-who">操作人</span>
          <span class="col-module">模块</span>
          <span class="col-op">操作</span>
          <span class="col-result">结果</span>
          <span class="col-cost">耗时</span>
          <span class="col-ip">来源</span>
        </div>

        <div v-if="loading" class="skeleton-rows">
          <div v-for="i in 6" :key="i" class="skeleton-row"></div>
        </div>

        <article v-for="(l, i) in list" v-else :key="l.id" class="row" :class="{ 'is-fail': l.result === 0 }"
                 :style="{ '--i': i }" :title="l.params || ''">
          <div class="cell-time">
            <span class="t-date">{{ dayOf(l.createTime) }}</span>
            <span class="t-clock">{{ clockOf(l.createTime) }}</span>
          </div>
          <div class="cell-who">
            <span class="who-name">{{ l.adminName }}</span>
            <span class="who-id">
              <!-- 同一个 #1 可能是后台管理员也可能是商家员工，标明来源才不会认错人 -->
              <em class="src-tag" :class="l.source === 'shop' ? 'is-shop' : 'is-admin'">
                {{ l.source === 'shop' ? '商家' : '后台' }}
              </em>#{{ l.adminId }}
            </span>
          </div>
          <div class="cell-module">
            <span class="module-pill" :class="'m-' + moduleTone(l.module)">{{ l.module }}</span>
          </div>
          <div class="cell-op">{{ l.operation }}</div>
          <div class="cell-result">
            <span class="result-pill" :class="l.result === 1 ? 'is-ok' : 'is-fail'">
              {{ l.result === 1 ? '成功' : '失败' }}
            </span>
          </div>
          <div class="cell-cost">{{ l.costMs == null ? '—' : l.costMs + 'ms' }}</div>
          <div class="cell-ip">{{ l.ip || '—' }}</div>
        </article>

        <div v-if="!loading && !list.length" class="empty">
          <p class="empty-title">还没有日志</p>
          <p class="empty-sub">后台登录/账号变更与商家的菜品/套餐改动都会自动记录；换模块或来源条件再看</p>
        </div>

        <footer v-if="pages > 1" class="pager">
          <button class="pg" type="button" :disabled="page <= 1" @click="go(page - 1)">上一页</button>
          <span class="pg-info">第 <strong class="tnum">{{ page }}</strong> / {{ pages }} 页</span>
          <button class="pg" type="button" :disabled="page >= pages" @click="go(page + 1)">下一页</button>
        </footer>
      </section>

      <p class="foot-note">
        日志只读：不提供删除与编辑入口。参数里的密码字段在写入时已替换为 ***。
        后台与商家共用一张表，靠「来源」区分 —— 同一个 #1 在两边是不同的人。
      </p>
    </div>
  </AppShell>
</template>

<script>
import AppShell from '../components/AppShell.vue'
import { listLogs, logModules, logSources, logSummary } from '../api/admin'

export default {
  name: 'Logs',
  components: { AppShell },
  data () {
    return {
      list: [],
      modules: [],
      module: '',
      sources: [],
      source: '',
      keyword: '',
      page: 1,
      size: 20,
      total: 0,
      pages: 0,
      summary: { lastDay: 0 },
      loading: true
    }
  },
  created () {
    logModules().then(m => { this.modules = m || [] }).catch(() => {})
    logSources().then(s => { this.sources = s || [] }).catch(() => {})
    logSummary().then(s => { this.summary = s || { lastDay: 0 } }).catch(() => {})
    this.load()
  },
  methods: {
    async load () {
      this.loading = true
      try {
        const data = await listLogs({
          module: this.module || undefined,
          source: this.source || undefined,
          keyword: this.keyword || undefined,
          page: this.page,
          size: this.size
        })
        this.list = data.list || []
        this.total = data.total || 0
        this.pages = data.pages || 0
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

    pickModule (m) {
      this.module = m
      this.reload()
    },

    pickSource (s) {
      this.source = s
      this.reload()
    },

    go (p) {
      if (p < 1 || p > this.pages) return
      this.page = p
      this.load()
    },

    dayOf (time) {
      return time ? String(time).slice(0, 10) : ''
    },

    clockOf (time) {
      return time ? String(time).slice(11, 19) : ''
    },

    moduleTone (module) {
      const map = {
        登录: 'login', login: 'login',
        账号: 'account', account: 'account',
        订单: 'order', order: 'order',
        菜品: 'dish', dish: 'dish',
        套餐: 'setmeal', setmeal: 'setmeal',
        配置: 'config', config: 'config',
        分类: 'category', category: 'category'
      }
      return map[module] || 'default'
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
  left: -12%;
  bottom: -62%;
  width: 52%;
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
  width: 168px;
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

/* 工具条 */
.toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-4);
  margin-top: var(--space-5);
  flex-wrap: wrap;
}

.chips {
  display: flex;
  align-items: center;
  gap: 2px;
  padding: 3px;
  border-radius: var(--r-full);
  background: var(--surface-2);
  box-shadow: inset 0 0 0 1px var(--line-soft);
}

.chip {
  height: 30px;
  padding: 0 14px;
  border-radius: var(--r-full);
  font-size: 12.5px;
  color: var(--ink-500);
}

.chip:hover {
  background: rgba(255, 255, 255, 0.7);
  color: var(--ink-800);
}

.chip.is-active {
  background: var(--card);
  color: var(--ink-900);
  font-weight: 650;
  box-shadow: 0 1px 2px rgba(20, 17, 14, 0.1);
}

/* W6 来源分段：后台 / 商家 */
.source-group {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  padding: 3px;
  border-radius: var(--r-full);
  background: var(--surface-2);
  box-shadow: inset 0 0 0 1px var(--line-soft);
}

.source-btn {
  height: 30px;
  padding: 0 14px;
  border-radius: var(--r-full);
  font-size: 12px;
  color: var(--ink-500);
}

.source-btn.is-on {
  background: var(--ink-900);
  color: #f6f1e9;
  font-weight: 600;
}

.count {
  font-size: 11.5px;
  color: var(--ink-400);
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
  grid-template-columns: 130px 120px 74px minmax(0, 1fr) 66px 64px 116px;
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
  min-height: 52px;
  border-bottom: 1px solid var(--line-soft);
  animation: row-in var(--duration-slow) var(--ease-smooth-out) both;
  animation-delay: calc(var(--i) * 18ms);
}

.row:last-child {
  border-bottom: 0;
}

.row.is-fail {
  background: rgba(200, 69, 43, 0.03);
}

@keyframes row-in {
  from { opacity: 0; transform: translateY(4px); }
  to { opacity: 1; transform: translateY(0); }
}

.cell-time {
  display: flex;
  flex-direction: column;
  gap: 1px;
  font-variant-numeric: tabular-nums;
}

.t-date {
  font-size: 10.5px;
  color: var(--ink-400);
}

.t-clock {
  font-size: 12.5px;
  color: var(--ink-800);
  font-family: var(--font-mono, ui-monospace, monospace);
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
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.who-id {
  font-size: 10px;
  color: var(--ink-300);
  font-family: var(--font-mono, ui-monospace, monospace);
}

/* 来源标记：同一个 #1 线上线下可能是两个人，必须写清来源 */
.src-tag {
  display: inline-block;
  margin-right: 4px;
  padding: 0 5px;
  border-radius: var(--r-full);
  font-style: normal;
  font-size: 9.5px;
  font-family: inherit;
}

.src-tag.is-shop {
  background: var(--ember-050);
  color: var(--ember-700);
}

.src-tag.is-admin {
  background: rgba(30, 122, 90, 0.1);
  color: var(--ok-700);
}

.module-pill {
  display: inline-block;
  padding: 2px 8px;
  border-radius: var(--r-full);
  font-size: 10.5px;
  background: var(--surface-2);
  color: var(--ink-500);
}

.module-pill.m-login {
  background: rgba(30, 122, 90, 0.1);
  color: var(--ok-700);
}

.module-pill.m-account {
  background: var(--ember-050);
  color: var(--ember-700);
}

.module-pill.m-order {
  background: rgba(176, 116, 31, 0.12);
  color: #8a5c14;
}

.module-pill.m-dish {
  background: rgba(200, 69, 43, 0.1);
  color: var(--ember-700);
}

.module-pill.m-setmeal {
  background: rgba(30, 122, 90, 0.1);
  color: var(--ok-700);
}

.cell-op {
  font-size: 12.5px;
  color: var(--ink-700);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.result-pill {
  display: inline-block;
  padding: 2px 8px;
  border-radius: var(--r-full);
  font-size: 10.5px;
}

.result-pill.is-ok {
  background: rgba(30, 122, 90, 0.1);
  color: var(--ok-700);
}

.result-pill.is-fail {
  background: rgba(200, 69, 43, 0.12);
  color: var(--ember-700);
}

.cell-cost,
.cell-ip {
  font-size: 11.5px;
  color: var(--ink-400);
  font-variant-numeric: tabular-nums;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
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
  height: 34px;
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

@media (max-width: 1040px) {
  .board-head {
    display: none;
  }

  /* 列多且宽度不固定，窄屏直接换行排，比硬套网格稳 */
  .row {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 6px 12px;
    padding: var(--space-3) var(--space-4);
  }

  .cell-time {
    flex: 0 0 auto;
  }

  .cell-op {
    flex: 1 1 100%;
    order: 5;
    white-space: normal;
  }

  .cell-result {
    margin-left: auto;
  }

  .cell-cost,
  .cell-ip {
    display: none;
  }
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
}
</style>
