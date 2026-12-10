<template>
  <AppShell title="骑手配送">
    <div class="page">
      <!-- 配送总览 -->
      <div class="ys-bento stat-row">
        <div class="ys-stat b-3">
          <span class="ys-stat-label">待派单</span>
          <span class="ys-stat-value tone-warn">{{ overview.pendingCount || 0 }}</span>
          <span class="ys-stat-hint">已付款未指派骑手</span>
        </div>
        <div class="ys-stat b-3">
          <span class="ys-stat-label">在线骑手</span>
          <span class="ys-stat-value">{{ overview.onlineRiders || 0 }}<span class="unit">/{{ overview.totalRiders || 0 }}</span></span>
          <span class="ys-stat-hint">空闲可接单</span>
        </div>
        <div class="ys-stat b-3">
          <span class="ys-stat-label">今日送达</span>
          <span class="ys-stat-value">{{ overview.todayDelivered || 0 }}</span>
          <span class="ys-stat-hint">单</span>
        </div>
        <div class="ys-stat b-3">
          <span class="ys-stat-label">平均配送时长</span>
          <span class="ys-stat-value">{{ overview.avgMinutes || 0 }}<span class="unit">分钟</span></span>
          <span class="ys-stat-hint">从派单到送达</span>
        </div>
      </div>

      <div class="two-col">
        <!-- 左：待派单 -->
        <section class="card">
          <header class="card-head">
            <h2>待派单</h2>
            <div class="head-right">
              <span class="card-sub">{{ pending.length }} 单</span>
              <button
                class="btn btn-primary btn-sm ys-pressable"
                :disabled="pending.length === 0 || assigning"
                @click="autoAssignAll"
              >一键派单</button>
            </div>
          </header>

          <div v-if="loading" class="skeleton-wrap">
            <SkeletonBlock variant="list" :rows="3" />
          </div>

          <div v-else-if="pending.length === 0" class="empty empty-sm">
            <p class="empty-title">没有待派的单</p>
            <p class="empty-sub">已付款的订单会自动出现在这里</p>
          </div>

          <ul v-else class="task-list">
            <li
              v-for="(t, i) in pending"
              :key="t.orderId"
              class="task-row ys-row-in"
              :style="{ '--i': Math.min(i, 8) }"
            >
              <div class="task-main">
                <span class="task-no mono">{{ t.orderNumber }}</span>
                <span class="task-addr">{{ t.address }}</span>
                <div class="task-meta">
                  <span>{{ t.consignee }}</span>
                  <span class="dot">·</span>
                  <span class="tnum">{{ t.phone }}</span>
                  <span class="dot">·</span>
                  <span class="tnum">¥{{ money(t.amount) }}</span>
                  <span v-if="t.distanceKm" class="dot">·</span>
                  <span v-if="t.distanceKm" class="tnum">{{ t.distanceKm }} km</span>
                </div>
              </div>
              <div class="task-ops">
                <button class="btn btn-primary btn-sm ys-pressable" @click="autoAssign(t.orderId)">自动派</button>
                <button class="btn btn-quiet btn-sm ys-pressable" @click="openAssign(t)">选骑手</button>
              </div>
            </li>
          </ul>
        </section>

        <!-- 右：骑手 -->
        <section class="card">
          <header class="card-head">
            <h2>骑手</h2>
            <button class="btn btn-ghost btn-sm ys-pressable" @click="openRider">
              ＋ 新增
            </button>
          </header>

          <div v-if="riders.length === 0" class="empty empty-sm">
            <p class="empty-title">还没有骑手</p>
            <p class="empty-sub">先添加骑手，才能派单</p>
          </div>

          <ul v-else class="rider-list">
            <li
              v-for="r in riders"
              :key="r.id"
              class="rider-row"
              :class="'is-' + r.status"
            >
              <span class="avatar" :class="avatarTone(r)">{{ (r.name || '骑')[0] }}</span>
              <div class="rider-main">
                <div class="rider-top">
                  <span class="rider-name">{{ r.name }}</span>
                  <span class="pill" :class="riderPill(r)">{{ riderText(r) }}</span>
                </div>
                <div class="rider-meta">
                  <span class="tnum">{{ r.phone }}</span>
                  <span class="dot">·</span>
                  <span>在手 {{ r.currentOrders || 0 }} 单</span>
                  <span class="dot">·</span>
                  <span>累计 {{ r.totalOrders || 0 }}</span>
                </div>
                <!-- 在手单数可视化：一眼看出谁快满了 -->
                <div class="load-bar">
                  <span
                    v-for="n in 5"
                    :key="n"
                    class="load-dot"
                    :class="{ 'is-on': n <= (r.currentOrders || 0) }"
                  ></span>
                </div>
              </div>
              <div class="rider-ops">
                <button
                  class="btn btn-quiet btn-sm ys-pressable"
                  @click="toggleStatus(r)"
                >{{ r.status === 3 ? '上线' : '下线' }}</button>
                <button
                  class="btn btn-danger-ghost btn-sm ys-pressable"
                  @click="askDeleteRider(r)"
                >删除</button>
              </div>
            </li>
          </ul>
        </section>
      </div>

      <!-- 进行中的配送 -->
      <section class="card deliver-card">
        <header class="card-head">
          <h2>进行中的配送</h2>
          <span class="card-sub">{{ activeDeliveries.length }} 单在路上</span>
        </header>

        <div v-if="activeDeliveries.length === 0" class="empty empty-sm">
          <p class="empty-title">目前没有在送的订单</p>
        </div>

        <ul v-else class="deliver-list">
          <li v-for="d in activeDeliveries" :key="d.orderId" class="deliver-row">
            <div class="dv-main">
              <div class="dv-top">
                <span class="task-no mono">{{ d.orderNumber }}</span>
                <span class="pill" :class="deliverPill(d)">{{ deliverText(d) }}</span>
              </div>
              <p class="dv-addr">{{ d.address }}</p>
              <div class="dv-meta">
                <span>骑手：{{ d.riderName || '—' }}</span>
                <span class="dot">·</span>
                <span>派单 {{ timeText(d.assignTime) }}</span>
                <span v-if="d.pickupTime" class="dot">·</span>
                <span v-if="d.pickupTime">取货 {{ timeText(d.pickupTime) }}</span>
              </div>
            </div>
            <div class="dv-ops">
              <button
                v-if="d.status === 2"
                class="btn btn-quiet btn-sm ys-pressable"
                @click="pickup(d.orderId)"
              >已取货</button>
              <button
                v-if="d.status === 3"
                class="btn btn-primary btn-sm ys-pressable"
                @click="arrive(d.orderId)"
              >标记送达</button>
              <button class="btn btn-danger-ghost btn-sm ys-pressable" @click="cancelTask(d.orderId)">取消</button>
            </div>
          </li>
        </ul>
      </section>
    </div>

    <!-- 选骑手 -->
    <transition name="ys-page">
      <div v-if="assignTarget" class="mask" @click.self="assignTarget = null">
        <div class="dialog">
          <header class="dlg-head">
            <h2>选择骑手</h2>
            <button class="icon-btn" aria-label="关闭" @click="assignTarget = null">×</button>
          </header>
          <div class="dlg-body">
            <p class="dlg-sub">订单 {{ assignTarget.orderNumber }}</p>
            <div v-if="available.length === 0" class="empty empty-sm">
              <p class="empty-title">现在没有空闲骑手</p>
              <p class="empty-sub">等骑手送完手上的单，或者让他们先上线</p>
            </div>
            <ul v-else class="pick-list">
              <li v-for="r in available" :key="r.id" class="pick-row">
                <span class="avatar avatar-ok">{{ (r.name || '骑')[0] }}</span>
                <div class="pick-main">
                  <span class="pick-name">{{ r.name }}</span>
                  <span class="pick-meta">在手 {{ r.currentOrders || 0 }} 单 · 累计 {{ r.totalOrders || 0 }} 单</span>
                </div>
                <button class="btn btn-primary btn-sm ys-pressable" @click="assign(r)">派给他</button>
              </li>
            </ul>
          </div>
        </div>
      </div>
    </transition>

    <!-- 新增骑手 -->
    <transition name="ys-page">
      <div v-if="riderFormVisible" class="mask" @click.self="riderFormVisible = false">
        <div class="dialog dialog-sm">
          <header class="dlg-head">
            <h2>{{ riderEditing ? '编辑骑手' : '新增骑手' }}</h2>
            <button class="icon-btn" aria-label="关闭" @click="riderFormVisible = false">×</button>
          </header>
          <div class="dlg-body">
            <div class="field">
              <label>姓名</label>
              <input v-model.trim="riderForm.name" type="text" placeholder="骑手姓名" maxlength="16" />
            </div>
            <div class="field">
              <label>手机号</label>
              <input v-model.trim="riderForm.phone" type="tel" placeholder="11 位手机号" maxlength="11" />
            </div>
            <p v-if="riderError" class="form-error">{{ riderError }}</p>
          </div>
          <footer class="dlg-foot">
            <button class="btn btn-ghost ys-pressable" @click="riderFormVisible = false">取消</button>
            <button class="btn btn-primary ys-pressable" :disabled="saving" @click="saveRider">
              {{ saving ? '保存中…' : '保存' }}
            </button>
          </footer>
        </div>
      </div>
    </transition>

    <!-- 删除骑手确认 -->
    <transition name="ys-page">
      <div v-if="deleteRiderTarget" class="mask" @click.self="deleteRiderTarget = null">
        <div class="dialog dialog-sm">
          <header class="dlg-head"><h2>删除「{{ deleteRiderTarget.name }}」？</h2></header>
          <div class="dlg-body">
            <p class="confirm-text">
              删除后无法再给他派单。如果手上有单，系统会拒绝删除 —— 骑着车呢。
            </p>
          </div>
          <footer class="dlg-foot">
            <button class="btn btn-ghost ys-pressable" @click="deleteRiderTarget = null">取消</button>
            <button class="btn btn-danger ys-pressable" :disabled="saving" @click="doDeleteRider">
              {{ saving ? '删除中…' : '确认删除' }}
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
import { money } from '../utils/format'
import { toastSuccess } from '../utils/toast'
import {
  listRiders, createRider, updateRider, deleteRider, availableRiders, setRiderStatus,
  deliveryOverview, pendingDeliveries, listDeliveries,
  autoAssignDelivery, manualAssignDelivery, pickupDelivery, arriveDelivery, cancelDelivery
} from '../api/shopExt'

export default {
  name: 'DeliveryManage',
  components: { AppShell, SkeletonBlock },
  data () {
    return {
      loading: true,
      saving: false,
      assigning: false,
      overview: {},
      pending: [],
      riders: [],
      deliveries: [],
      available: [],
      assignTarget: null,
      riderFormVisible: false,
      riderEditing: false,
      riderForm: { id: null, name: '', phone: '' },
      riderError: '',
      deleteRiderTarget: null
    }
  },
  computed: {
    activeDeliveries () {
      return this.deliveries.filter(d => d.status === 2 || d.status === 3)
    }
  },
  created () {
    this.load()
    // 30 秒刷一次：配送状态变化比订单慢，不必 10 秒那么密
    this.timer = setInterval(() => {
      if (!document.hidden) this.load(true)
    }, 30000)
  },
  beforeDestroy () {
    clearInterval(this.timer)
  },
  methods: {
    money,
    timeText (t) {
      if (!t) return '—'
      const s = String(t).replace('T', ' ')
      return s.length >= 16 ? s.slice(11, 16) : s
    },
    avatarTone (r) {
      if (r.status === 3) return 'avatar-mute'
      if ((r.currentOrders || 0) >= 5) return 'avatar-warn'
      if ((r.currentOrders || 0) === 0) return 'avatar-ok'
      return 'avatar-busy'
    },
    riderText (r) {
      if (r.status === 3) return '离线'
      if ((r.currentOrders || 0) >= 5) return '满负荷'
      if ((r.currentOrders || 0) === 0) return '空闲'
      return '配送中'
    },
    riderPill (r) {
      if (r.status === 3) return 'pill-mute'
      if ((r.currentOrders || 0) >= 5) return 'pill-warn'
      if ((r.currentOrders || 0) === 0) return 'pill-ok'
      return 'pill-info'
    },
    deliverText (d) {
      if (d.status === 2) return '已派单'
      if (d.status === 3) return '配送中'
      return '未知'
    },
    deliverPill (d) {
      return d.status === 2 ? 'pill-info' : 'pill-warn'
    },
    load (silent) {
      if (!silent) this.loading = true
      return Promise.all([
        deliveryOverview().then(o => { this.overview = o || {} }),
        pendingDeliveries().then(p => { this.pending = p || [] }),
        listRiders().then(r => { this.riders = r || [] }),
        listDeliveries({ scope: 'active' }).then(d => { this.deliveries = d || [] })
      ])
        .catch(() => {})
        .finally(() => { this.loading = false })
    },
    autoAssign (orderId) {
      if (!orderId) return
      this.assigning = true
      autoAssignDelivery(orderId)
        .then(() => {
          toastSuccess('已自动派单')
          return this.load(true)
        })
        .catch(() => {})
        .finally(() => { this.assigning = false })
    },
    /**
     * 一键派单：把待派单依次自动分给骑手。
     *
     * 为什么要串行而不是并发：后端每派一单都会重新挑「在手最少」的骑手，
     * 并发发出去会让几单都挑中同一个刚空闲的骑手，结果他一下拿 3 单。
     * 串行才能让分配真正均衡。
     */
    autoAssignAll () {
      if (this.pending.length === 0) return
      this.assigning = true
      const ids = this.pending.map(p => p.orderId)
      const step = (idx) => {
        if (idx >= ids.length) {
          this.assigning = false
          this.load(true)
          return
        }
        autoAssignDelivery(ids[idx])
          .catch(() => {})
          .finally(() => step(idx + 1))
      }
      step(0)
    },
    openAssign (t) {
      this.assignTarget = t
      availableRiders()
        .then(list => { this.available = list || [] })
        .catch(() => { this.available = [] })
    },
    assign (rider) {
      this.saving = true
      manualAssignDelivery({ orderId: this.assignTarget.orderId, riderId: rider.id })
        .then(() => {
          toastSuccess(`已派给 ${rider.name}`)
          this.assignTarget = null
          return this.load(true)
        })
        .catch(() => {})
        .finally(() => { this.saving = false })
    },
    pickup (orderId) {
      pickupDelivery(orderId)
        .then(() => { toastSuccess('已取货'); this.load(true) })
        .catch(() => {})
    },
    arrive (orderId) {
      arriveDelivery(orderId)
        .then(() => { toastSuccess('已送达'); this.load(true) })
        .catch(() => {})
    },
    cancelTask (orderId) {
      cancelDelivery(orderId)
        .then(() => { toastSuccess('已取消配送'); this.load(true) })
        .catch(() => {})
    },
    openRider () {
      this.riderEditing = false
      this.riderForm = { id: null, name: '', phone: '' }
      this.riderError = ''
      this.riderFormVisible = true
    },
    saveRider () {
      const f = this.riderForm
      if (!f.name) { this.riderError = '填一下骑手姓名'; return }
      if (!/^1\d{10}$/.test(f.phone)) { this.riderError = '手机号要是 11 位，以 1 开头'; return }
      this.saving = true
      const task = this.riderEditing
        ? updateRider(f.id, { name: f.name, phone: f.phone })
        : createRider({ name: f.name, phone: f.phone })
      task
        .then(() => {
          toastSuccess(this.riderEditing ? '已更新' : '已添加')
          this.riderFormVisible = false
          return this.load(true)
        })
        .catch(e => { this.riderError = (e && e.message) || '保存失败' })
        .finally(() => { this.saving = false })
    },
    toggleStatus (r) {
      const next = r.status === 3 ? 1 : 3
      setRiderStatus(r.id, next)
        .then(() => {
          r.status = next
          toastSuccess(next === 3 ? '已下线' : '已上线')
        })
        .catch(() => {})
    },
    askDeleteRider (r) {
      this.deleteRiderTarget = r
    },
    doDeleteRider () {
      this.saving = true
      deleteRider(this.deleteRiderTarget.id)
        .then(() => {
          toastSuccess('已删除')
          this.deleteRiderTarget = null
          return this.load(true)
        })
        .catch(() => {})
        .finally(() => { this.saving = false })
    }
  }
}
</script>

<style scoped>
.page { padding: var(--space-5); max-width: 1240px; }

.stat-row { margin-bottom: var(--space-4); }
.tone-warn { color: var(--warn-600); }
.unit { font-size: 13px; color: var(--ink-400); margin-left: 2px; }

.two-col {
  display: grid;
  grid-template-columns: 1.35fr 1fr;
  gap: var(--space-4);
  margin-bottom: var(--space-4);
}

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
  gap: var(--space-3);
  padding: var(--space-4) var(--space-5);
  border-bottom: 1px solid var(--line-soft);
}

.card-head h2 { font-size: var(--fs-h2); font-weight: 650; }
.card-sub { font-size: var(--fs-sm); color: var(--ink-400); }
.head-right { display: flex; align-items: center; gap: var(--space-3); }

/* ---------- 待派单 ---------- */
.task-list { list-style: none; }

.task-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-4);
  padding: var(--space-4) var(--space-5);
  border-bottom: 1px solid var(--line-soft);
  transition: background-color 80ms ease;
}

.task-row:last-child { border-bottom: 0; }
.task-row:hover { background: var(--surface-2); }

.task-main { min-width: 0; display: flex; flex-direction: column; gap: 3px; }
.task-no { font-size: var(--fs-sm); font-weight: 600; color: var(--ink-800); }
.task-addr {
  font-size: var(--fs-sm);
  color: var(--ink-600);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.task-meta {
  font-size: var(--fs-xs);
  color: var(--ink-400);
  font-variant-numeric: tabular-nums;
}

.task-meta .dot { margin: 0 5px; opacity: 0.5; }
.task-ops { display: flex; gap: 6px; flex-shrink: 0; }

/* ---------- 骑手 ---------- */
.rider-list { list-style: none; }

.rider-row {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px var(--space-5);
  border-bottom: 1px solid var(--line-soft);
}

.rider-row:last-child { border-bottom: 0; }
.rider-row.is-3 { opacity: 0.55; }

.avatar {
  width: 36px;
  height: 36px;
  border-radius: var(--r-full);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 15px;
  font-weight: 600;
  flex-shrink: 0;
}

.avatar-ok { background: var(--ok-050); color: var(--ok-700); }
.avatar-busy { background: var(--info-050); color: var(--info-700); }
.avatar-warn { background: var(--warn-050); color: var(--warn-700); }
.avatar-mute { background: var(--neutral-050); color: var(--ink-400); }

.rider-main { flex: 1; min-width: 0; }

.rider-top {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 2px;
}

.rider-name { font-size: var(--fs-sm); font-weight: 650; color: var(--ink-800); }

.rider-meta {
  font-size: var(--fs-xs);
  color: var(--ink-400);
  font-variant-numeric: tabular-nums;
}

.rider-meta .dot { margin: 0 5px; opacity: 0.5; }

/* 在手单数用 5 个点表示：比数字更快扫出来 */
.load-bar { display: flex; gap: 3px; margin-top: 5px; }

.load-dot {
  width: 12px;
  height: 3px;
  border-radius: 2px;
  background: var(--line);
  transition: background-color 150ms ease;
}

.load-dot.is-on { background: var(--ember-500); }

.rider-ops { display: flex; gap: 4px; flex-shrink: 0; }

/* ---------- 进行中 ---------- */
.deliver-card { margin-top: 0; }
.deliver-list { list-style: none; }

.deliver-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-4);
  padding: var(--space-4) var(--space-5);
  border-bottom: 1px solid var(--line-soft);
}

.deliver-row:last-child { border-bottom: 0; }

.dv-main { min-width: 0; flex: 1; }

.dv-top {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 3px;
}

.dv-addr {
  font-size: var(--fs-sm);
  color: var(--ink-600);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.dv-meta {
  margin-top: 3px;
  font-size: var(--fs-xs);
  color: var(--ink-400);
  font-variant-numeric: tabular-nums;
}

.dv-meta .dot { margin: 0 5px; opacity: 0.5; }
.dv-ops { display: flex; gap: 4px; flex-shrink: 0; }

/* ---------- 通用 ---------- */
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
.pill-info { background: var(--info-050); color: var(--info-700); }
.pill-mute { background: var(--neutral-050); color: var(--ink-500); }

.mono { font-family: var(--font-mono); letter-spacing: -0.02em; }

.empty { padding: var(--space-8) var(--space-5); text-align: center; }
.empty-sm { padding: var(--space-6) var(--space-5); }
.empty-title { font-size: 14px; font-weight: 600; color: var(--ink-700); }
.empty-sub { margin-top: 5px; font-size: var(--fs-sm); color: var(--ink-400); }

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
  max-width: 440px;
  max-height: 84vh;
  display: flex;
  flex-direction: column;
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

.dlg-body { padding: var(--space-5); overflow-y: auto; }

.dlg-sub {
  margin-bottom: var(--space-4);
  font-size: var(--fs-sm);
  color: var(--ink-500);
  font-family: var(--font-mono);
}

.pick-list { list-style: none; }

.pick-row {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 10px 0;
  border-bottom: 1px solid var(--line-soft);
}

.pick-row:last-child { border-bottom: 0; }

.pick-main { flex: 1; display: flex; flex-direction: column; gap: 2px; }
.pick-name { font-size: var(--fs-sm); font-weight: 650; color: var(--ink-800); }
.pick-meta { font-size: var(--fs-xs); color: var(--ink-400); }

.field { margin-bottom: var(--space-4); }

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

.form-error {
  padding: 9px 12px;
  border-radius: var(--r-md);
  background: var(--danger-050);
  color: var(--danger-700);
  font-size: var(--fs-sm);
}

.confirm-text {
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

@media (max-width: 980px) {
  .two-col { grid-template-columns: 1fr; }
  .stat-row { grid-template-columns: 1fr 1fr; }
  .stat-row > * { grid-column: span 1; }
}
</style>
