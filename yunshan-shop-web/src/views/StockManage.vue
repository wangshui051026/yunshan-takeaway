<template>
  <AppShell title="库存与沽清">
    <div class="page">
      <!-- 总览：四个数决定今天的备菜节奏 -->
      <div class="ys-bento stat-row">
        <div class="ys-stat b-3">
          <span class="ys-stat-label">在售菜品</span>
          <span class="ys-stat-value">{{ overview.onSaleCount || 0 }}</span>
          <span class="ys-stat-hint">今日可点</span>
        </div>
        <div class="ys-stat b-3">
          <span class="ys-stat-label">已沽清</span>
          <span class="ys-stat-value tone-danger">{{ overview.soldoutCount || 0 }}</span>
          <span class="ys-stat-hint">顾客看不到</span>
        </div>
        <div class="ys-stat b-3">
          <span class="ys-stat-label">低库存预警</span>
          <span class="ys-stat-value tone-warn">{{ overview.lowStockCount || 0 }}</span>
          <span class="ys-stat-hint">剩余不足 10 份</span>
        </div>
        <div class="ys-stat b-3">
          <span class="ys-stat-label">今日总销量</span>
          <span class="ys-stat-value">{{ overview.totalSold || 0 }}</span>
          <span class="ys-stat-hint">份</span>
        </div>
      </div>

      <section class="card">
        <header class="card-head">
          <h2>今日库存</h2>
          <div class="head-right">
            <label class="date-pick">
              <input v-model="date" type="date" @change="load" />
            </label>
            <div class="seg">
              <button
                v-for="f in filters"
                :key="f.key"
                class="seg-btn"
                :class="{ 'is-on': filter === f.key }"
                @click="filter = f.key"
              >{{ f.label }}</button>
            </div>
          </div>
        </header>

        <div v-if="loading" class="skeleton-wrap">
          <SkeletonBlock variant="table" :rows="6" />
        </div>

        <div v-else-if="visible.length === 0" class="empty">
          <p class="empty-title">{{ emptyTitle }}</p>
          <p class="empty-sub">换个筛选条件，或者先去菜品管理添加菜品</p>
        </div>

        <div v-else class="table-wrap">
          <table class="stock-table">
            <thead>
              <tr>
                <th class="col-dish">菜品</th>
                <th class="col-num">总量</th>
                <th class="col-num">已售</th>
                <th class="col-num">剩余</th>
                <th class="col-bar">消耗进度</th>
                <th class="col-state">状态</th>
                <th class="col-ops">操作</th>
              </tr>
            </thead>
            <tbody>
              <tr
                v-for="(s, i) in visible"
                :key="s.dishId"
                class="ys-row-in"
                :class="{ 'is-soldout': s.soldout === 1, 'is-low': isLow(s) }"
                :style="{ '--i': Math.min(i, 12) }"
              >
                <td class="col-dish">
                  <div class="dish-cell">
                    <img v-if="s.image" :src="s.image" :alt="s.dishName" class="thumb" />
                    <span v-else class="thumb thumb-fallback">{{ (s.dishName || '菜')[0] }}</span>
                    <div class="dish-meta">
                      <span class="dish-name">{{ s.dishName }}</span>
                      <span class="dish-cat">{{ s.categoryName || '未分类' }}</span>
                    </div>
                  </div>
                </td>
                <td class="col-num tnum">
                  <span v-if="s.totalStock === 0" class="unlimited">不限量</span>
                  <span v-else>{{ s.totalStock }}</span>
                </td>
                <td class="col-num tnum">{{ s.soldCount || 0 }}</td>
                <td class="col-num tnum" :class="{ 'tone-danger': isLow(s) }">
                  {{ s.totalStock === 0 ? '—' : remain(s) }}
                </td>
                <td class="col-bar">
                  <div v-if="s.totalStock > 0" class="bar">
                    <span
                      class="bar-fill ys-hbar"
                      :class="{ 'is-danger': isLow(s), 'is-full': remain(s) === 0 }"
                      :style="{ width: soldPercent(s) + '%' }"
                    ></span>
                  </div>
                  <span v-else class="muted">—</span>
                </td>
                <td class="col-state">
                  <span class="pill" :class="stateClass(s)">{{ stateText(s) }}</span>
                </td>
                <td class="col-ops">
                  <button class="btn btn-quiet btn-sm ys-pressable" @click="openEdit(s)">改库存</button>
                  <button
                    v-if="s.soldout === 1"
                    class="btn btn-primary btn-sm ys-pressable"
                    @click="restore(s)"
                  >恢复</button>
                  <button
                    v-else
                    class="btn btn-danger-ghost btn-sm ys-pressable"
                    @click="askSoldout(s)"
                  >沽清</button>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>

      <!-- 沽清记录：谁在什么时候关的，要能追溯 -->
      <section v-if="records.length" class="card records-card">
        <header class="card-head">
          <h2>沽清记录</h2>
          <span class="card-sub">{{ date }} 共 {{ records.length }} 条</span>
        </header>
        <ul class="record-list">
          <li v-for="r in records" :key="r.id" class="record-row ys-row-in" :style="{ '--i': r.id % 8 }">
            <span class="rec-time tnum">{{ timeText(r.createTime) }}</span>
            <span class="rec-action" :class="r.action === 1 ? 'is-out' : 'is-back'">
              {{ r.action === 1 ? '沽清' : '恢复' }}
            </span>
            <span class="rec-dish">{{ r.dishName || ('菜品 #' + r.dishId) }}</span>
            <span class="rec-reason">{{ r.reason || '—' }}</span>
          </li>
        </ul>
      </section>
    </div>

    <!-- 改库存 -->
    <transition name="ys-page">
      <div v-if="editTarget" class="mask" @click.self="editTarget = null">
        <div class="dialog dialog-sm">
          <header class="dlg-head">
            <h2>设置库存</h2>
            <button class="icon-btn" aria-label="关闭" @click="editTarget = null">×</button>
          </header>
          <div class="dlg-body">
            <p class="dlg-dish">{{ editTarget.dishName }}</p>
            <div class="field">
              <label>今日总量</label>
              <input v-model.number="editForm.totalStock" type="number" min="0" step="1" />
              <p class="field-hint">
                填 0 表示不限量。已售 {{ editTarget.soldCount || 0 }} 份，
                总量不能小于已售数。
              </p>
            </div>
            <p v-if="editError" class="form-error">{{ editError }}</p>
          </div>
          <footer class="dlg-foot">
            <button class="btn btn-ghost ys-pressable" @click="editTarget = null">取消</button>
            <button class="btn btn-primary ys-pressable" :disabled="saving" @click="saveStock">
              {{ saving ? '保存中…' : '保存' }}
            </button>
          </footer>
        </div>
      </div>
    </transition>

    <!-- 沽清确认 -->
    <transition name="ys-page">
      <div v-if="soldoutTarget" class="mask" @click.self="soldoutTarget = null">
        <div class="dialog dialog-sm">
          <header class="dlg-head">
            <h2>沽清「{{ soldoutTarget.dishName }}」？</h2>
          </header>
          <div class="dlg-body">
            <p class="confirm-text">
              沽清后顾客在小程序里看不到这道菜，购物车里已有的也会被清掉。
              明天会自动恢复（按日重置）。
            </p>
            <div class="field">
              <label>原因（可选，方便复盘）</label>
              <input v-model.trim="soldoutReason" type="text"
                     placeholder="如「食材用完」「临打烊」" maxlength="60" />
            </div>
          </div>
          <footer class="dlg-foot">
            <button class="btn btn-ghost ys-pressable" @click="soldoutTarget = null">取消</button>
            <button class="btn btn-danger ys-pressable" :disabled="saving" @click="doSoldout">
              {{ saving ? '处理中…' : '确认沽清' }}
            </button>
          </footer>
        </div>
      </div>
    </transition>
  </AppShell>
</template>

<script>
import AppShell from '../components/AppShell.vue'
import SkeletonBlock from '../components/SkeletonBlock.vue'
import { toastSuccess } from '../utils/toast'
import {
  listStock, stockOverview, setStock, soldoutDish, restoreDish,
  listSoldoutRecords
} from '../api/shopExt'

const LOW_THRESHOLD = 10

function today () {
  const d = new Date()
  const m = String(d.getMonth() + 1).padStart(2, '0')
  const day = String(d.getDate()).padStart(2, '0')
  return `${d.getFullYear()}-${m}-${day}`
}

export default {
  name: 'StockManage',
  components: { AppShell, SkeletonBlock },
  data () {
    return {
      loading: true,
      saving: false,
      date: today(),
      list: [],
      overview: {},
      records: [],
      filter: 'all',
      filters: [
        { key: 'all', label: '全部' },
        { key: 'low', label: '低库存' },
        { key: 'out', label: '已沽清' }
      ],
      editTarget: null,
      editForm: { totalStock: 0 },
      editError: '',
      soldoutTarget: null,
      soldoutReason: ''
    }
  },
  computed: {
    visible () {
      if (this.filter === 'low') return this.list.filter(s => this.isLow(s))
      if (this.filter === 'out') return this.list.filter(s => s.soldout === 1)
      return this.list
    },
    emptyTitle () {
      if (this.filter === 'low') return '没有低库存的菜'
      if (this.filter === 'out') return '没有沽清的菜'
      return '这一天还没有库存记录'
    }
  },
  created () {
    this.load()
  },
  methods: {
    remain (s) {
      if (!s.totalStock) return 0
      return Math.max(0, s.totalStock - (s.soldCount || 0))
    },
    isLow (s) {
      if (s.soldout === 1) return false
      if (!s.totalStock) return false
      const r = this.remain(s)
      return r > 0 && r <= LOW_THRESHOLD
    },
    soldPercent (s) {
      if (!s.totalStock) return 0
      const p = ((s.soldCount || 0) / s.totalStock) * 100
      return Math.max(0, Math.min(100, Math.round(p)))
    },
    stateText (s) {
      if (s.soldout === 1) return '已沽清'
      if (!s.totalStock) return '不限量'
      const r = this.remain(s)
      if (r === 0) return '已售完'
      if (r <= LOW_THRESHOLD) return `仅剩 ${r}`
      return '正常'
    },
    stateClass (s) {
      if (s.soldout === 1) return 'pill-danger'
      if (!s.totalStock) return 'pill-mute'
      const r = this.remain(s)
      if (r === 0) return 'pill-danger'
      if (r <= LOW_THRESHOLD) return 'pill-warn'
      return 'pill-ok'
    },
    timeText (t) {
      if (!t) return '—'
      // 后端给的是 2026-12-10T13:25:23 这种格式
      const s = String(t).replace('T', ' ')
      return s.length >= 16 ? s.slice(11, 16) : s
    },
    load () {
      this.loading = true
      return Promise.all([
        listStock({ date: this.date }).then(list => { this.list = list || [] }),
        stockOverview(this.date).then(o => { this.overview = o || {} }),
        listSoldoutRecords(this.date).then(r => { this.records = r || [] })
      ])
        .catch(() => {})
        .finally(() => { this.loading = false })
    },
    openEdit (s) {
      this.editTarget = s
      this.editForm = { totalStock: s.totalStock || 0 }
      this.editError = ''
    },
    saveStock () {
      const v = Number(this.editForm.totalStock)
      if (!(v >= 0)) {
        this.editError = '库存不能是负数'
        return
      }
      const sold = this.editTarget.soldCount || 0
      if (v > 0 && v < sold) {
        this.editError = `已经卖出 ${sold} 份，总量不能小于它`
        return
      }
      this.saving = true
      setStock({ dishId: this.editTarget.dishId, date: this.date, totalStock: v })
        .then(() => {
          toastSuccess('库存已更新')
          this.editTarget = null
          return this.load()
        })
        .catch(e => { this.editError = (e && e.message) || '保存失败' })
        .finally(() => { this.saving = false })
    },
    askSoldout (s) {
      this.soldoutTarget = s
      this.soldoutReason = ''
    },
    doSoldout () {
      this.saving = true
      soldoutDish({ dishId: this.soldoutTarget.dishId, reason: this.soldoutReason })
        .then(() => {
          toastSuccess('已沽清')
          this.soldoutTarget = null
          return this.load()
        })
        .catch(() => {})
        .finally(() => { this.saving = false })
    },
    restore (s) {
      restoreDish({ dishId: s.dishId })
        .then(() => {
          toastSuccess('已恢复售卖')
          return this.load()
        })
        .catch(() => {})
    }
  }
}
</script>

<style scoped>
.page { padding: var(--space-5); max-width: 1180px; }

.stat-row { margin-bottom: var(--space-4); }

.tone-danger { color: var(--danger-600); }
.tone-warn { color: var(--warn-600); }

.card {
  background: var(--card);
  border-radius: var(--r-lg);
  box-shadow: var(--sh-sm), inset 0 0 0 1px var(--line-soft);
  overflow: hidden;
}

.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-4);
  padding: var(--space-4) var(--space-5);
  border-bottom: 1px solid var(--line-soft);
  flex-wrap: wrap;
}

.card-head h2 { font-size: var(--fs-h2); font-weight: 650; }
.card-sub { font-size: var(--fs-sm); color: var(--ink-400); }
.head-right { display: flex; align-items: center; gap: var(--space-3); }

.date-pick input {
  padding: 6px 10px;
  border: 1px solid var(--line);
  border-radius: var(--r-full);
  font-size: var(--fs-sm);
  background: var(--card);
  font-family: inherit;
}

.seg {
  display: inline-flex;
  padding: 3px;
  background: var(--surface-2);
  border-radius: var(--r-full);
}

.seg-btn {
  padding: 5px 14px;
  border: 0;
  background: transparent;
  border-radius: var(--r-full);
  font-size: var(--fs-sm);
  color: var(--ink-500);
  cursor: pointer;
  transition: background-color 150ms ease, color 150ms ease;
}

.seg-btn.is-on {
  background: var(--card);
  color: var(--ink-900);
  font-weight: 600;
  box-shadow: var(--sh-xs);
}

/* ---------- 表格 ---------- */
.table-wrap { overflow-x: auto; }

.stock-table {
  width: 100%;
  border-collapse: collapse;
  font-size: var(--fs-sm);
}

.stock-table thead th {
  padding: 10px var(--space-4);
  text-align: left;
  font-size: var(--fs-xs);
  font-weight: 600;
  letter-spacing: 0.06em;
  color: var(--ink-400);
  text-transform: uppercase;
  background: var(--surface-2);
  white-space: nowrap;
}

.stock-table tbody td {
  padding: 12px var(--space-4);
  border-bottom: 1px solid var(--line-soft);
  vertical-align: middle;
}

.stock-table tbody tr:last-child td { border-bottom: 0; }
.stock-table tbody tr:hover { background: var(--surface-2); }
.stock-table tbody tr.is-soldout { opacity: 0.56; }

.col-num { text-align: right; width: 76px; }
.col-bar { width: 140px; }
.col-state { width: 96px; }
.col-ops { width: 170px; text-align: right; }

.tnum { font-variant-numeric: tabular-nums; }

.dish-cell { display: flex; align-items: center; gap: 10px; }

.thumb {
  width: 38px;
  height: 38px;
  border-radius: var(--r-sm);
  object-fit: cover;
  background: var(--surface-2);
  flex-shrink: 0;
}

.thumb-fallback {
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 15px;
  font-weight: 600;
  color: var(--ink-300);
}

.dish-meta { display: flex; flex-direction: column; gap: 2px; min-width: 0; }
.dish-name { font-weight: 600; color: var(--ink-800); }
.dish-cat { font-size: var(--fs-xs); color: var(--ink-400); }

.unlimited { color: var(--ink-300); font-size: var(--fs-xs); }
.muted { color: var(--ink-300); }

.bar {
  height: 5px;
  border-radius: var(--r-full);
  background: var(--surface-2);
  overflow: hidden;
}

.bar-fill {
  display: block;
  height: 100%;
  border-radius: var(--r-full);
  background: linear-gradient(90deg, var(--ok-600), #4f9b6a);
  transform-origin: left center;
}

.bar-fill.is-danger { background: linear-gradient(90deg, var(--danger-600), #c4493a); }
.bar-fill.is-full { background: var(--danger-600); }

.pill {
  display: inline-block;
  padding: 2px 9px;
  border-radius: var(--r-full);
  font-size: var(--fs-micro);
  font-weight: 600;
  white-space: nowrap;
}

.pill-ok { background: var(--ok-050); color: var(--ok-700); }
.pill-warn { background: var(--warn-050); color: var(--warn-700); }
.pill-danger { background: var(--danger-050); color: var(--danger-700); }
.pill-mute { background: var(--neutral-050); color: var(--ink-500); }

.col-ops .btn + .btn { margin-left: 4px; }

/* ---------- 记录 ---------- */
.records-card { margin-top: var(--space-4); }
.record-list { list-style: none; }

.record-row {
  display: grid;
  grid-template-columns: 64px 56px 1fr 1.4fr;
  gap: var(--space-3);
  align-items: center;
  padding: 9px var(--space-5);
  border-bottom: 1px solid var(--line-soft);
  font-size: var(--fs-sm);
}

.record-row:last-child { border-bottom: 0; }
.rec-time { color: var(--ink-400); font-variant-numeric: tabular-nums; }

.rec-action {
  font-size: var(--fs-micro);
  font-weight: 600;
  padding: 1px 8px;
  border-radius: var(--r-full);
  text-align: center;
}

.rec-action.is-out { background: var(--danger-050); color: var(--danger-700); }
.rec-action.is-back { background: var(--ok-050); color: var(--ok-700); }

.rec-dish { font-weight: 600; color: var(--ink-800); }
.rec-reason { color: var(--ink-400); font-size: var(--fs-xs); }

/* ---------- 空态 / 骨架 ---------- */
.empty { padding: var(--space-8) var(--space-5); text-align: center; }
.empty-title { font-size: 15px; font-weight: 600; color: var(--ink-700); }
.empty-sub { margin-top: 6px; font-size: var(--fs-sm); color: var(--ink-400); }
.skeleton-wrap { padding: var(--space-3) 0; }

/* ---------- 弹层 ---------- */
.mask {
  position: fixed;
  inset: 0;
  z-index: var(--z-backdrop);
  display: flex;
  align-items: center;
  justify-content: center;
  padding: var(--space-5);
  background: rgba(20, 17, 14, 0.42);
  backdrop-filter: blur(2px);
}

.dialog {
  width: 100%;
  max-width: 420px;
  background: var(--card);
  border-radius: var(--r-xl);
  box-shadow: var(--sh-xl);
  overflow: hidden;
}

.dlg-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: var(--space-4) var(--space-5);
  border-bottom: 1px solid var(--line-soft);
}

.dlg-head h2 { font-size: var(--fs-h2); font-weight: 650; }

.icon-btn {
  width: 28px;
  height: 28px;
  border: 0;
  border-radius: var(--r-sm);
  background: transparent;
  font-size: 20px;
  line-height: 1;
  color: var(--ink-400);
  cursor: pointer;
}

.icon-btn:hover { background: var(--surface-2); }

.dlg-body { padding: var(--space-5); }

.dlg-dish {
  font-size: 15px;
  font-weight: 650;
  color: var(--ink-800);
  margin-bottom: var(--space-4);
}

.field { margin-bottom: var(--space-3); }

.field label {
  display: block;
  margin-bottom: 6px;
  font-size: var(--fs-sm);
  font-weight: 600;
  color: var(--ink-600);
}

.field input {
  width: 100%;
  padding: 9px 12px;
  border: 1px solid var(--line);
  border-radius: var(--r-md);
  font-size: var(--fs-body);
  font-family: inherit;
  background: var(--card);
}

.field input:focus {
  outline: 0;
  border-color: var(--ember-400);
  box-shadow: 0 0 0 3px rgba(200, 69, 43, 0.1);
}

.field-hint {
  margin-top: 4px;
  font-size: var(--fs-xs);
  color: var(--ink-300);
}

.form-error {
  margin-top: var(--space-3);
  padding: 9px 12px;
  border-radius: var(--r-md);
  background: var(--danger-050);
  color: var(--danger-700);
  font-size: var(--fs-sm);
}

.confirm-text {
  margin-bottom: var(--space-4);
  font-size: var(--fs-body);
  line-height: 1.7;
  color: var(--ink-600);
}

.dlg-foot {
  display: flex;
  justify-content: flex-end;
  gap: var(--space-2);
  padding: var(--space-4) var(--space-5);
  border-top: 1px solid var(--line-soft);
  background: var(--surface-2);
}

@media (max-width: 900px) {
  .stat-row { grid-template-columns: 1fr 1fr; }
  .stat-row > * { grid-column: span 1; }
  .record-row { grid-template-columns: 56px 48px 1fr; }
  .rec-reason { display: none; }
}
</style>
