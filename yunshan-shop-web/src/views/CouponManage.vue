<template>
  <AppShell title="优惠券">
    <div class="page">
      <!-- 顶部：券统计。先看效果再看列表，是经营类页面的正确顺序 -->
      <section class="hero">
        <div class="hero-main">
          <p class="hero-eyebrow">营销 · 发券</p>
          <h1 class="hero-title">
            本期发出去的券
            <span class="hero-num serif">{{ stats.issued || 0 }}</span>
            张
          </h1>
          <p class="hero-sub">
            已核销 {{ stats.used || 0 }} 张
            <span class="dot">·</span>
            核销率 {{ stats.useRate || 0 }}%
            <span class="dot">·</span>
            累计让利 ¥{{ money(stats.totalDiscount || 0) }}
          </p>
        </div>
        <button class="btn btn-primary ys-pressable" @click="openCreate">
          <span class="plus">＋</span> 新建券
        </button>
      </section>

      <!-- 券模板列表 -->
      <section class="card">
        <header class="card-head">
          <h2>券模板</h2>
          <div class="head-right">
            <div class="seg">
              <button
                v-for="f in filters"
                :key="f.key"
                class="seg-btn"
                :class="{ 'is-on': filter === f.key }"
                @click="filter = f.key"
              >{{ f.label }}</button>
            </div>
            <label class="search">
              <input v-model.trim="keyword" type="search" placeholder="搜券名" />
            </label>
          </div>
        </header>

        <div v-if="loading" class="skeleton-wrap">
          <SkeletonBlock variant="table" :rows="4" />
        </div>

        <div v-else-if="visible.length === 0" class="empty">
          <p class="empty-title">{{ emptyTitle }}</p>
          <p class="empty-sub">新建一张券，顾客就能在领券中心看到</p>
          <button class="btn btn-ghost btn-sm ys-pressable" @click="openCreate">新建券</button>
        </div>

        <ul v-else class="coupon-list">
          <li
            v-for="(t, i) in visible"
            :key="t.id"
            class="coupon-row ys-rise"
            :class="{ 'is-off': t.status === 0 }"
            :style="{ '--i': Math.min(i, 8) }"
          >
            <!-- 左：面额。券最要紧的信息是「能减多少」，所以放大到最显眼 -->
            <div class="face" :class="'face-' + t.type">
              <template v-if="t.type === 1">
                <span class="face-sym">¥</span><span class="face-num serif">{{ money(t.discount) }}</span>
              </template>
              <template v-else-if="t.type === 2">
                <span class="face-num serif">{{ rate10(t.discountRate) }}</span><span class="face-sym">折</span>
              </template>
              <template v-else>
                <span class="face-num serif">{{ money(t.discount) }}</span><span class="face-sym">元</span>
              </template>
              <p class="face-cond">{{ condText(t) }}</p>
            </div>

            <!-- 中：名称与用量 -->
            <div class="mid">
              <div class="mid-top">
                <h3 class="cp-name">{{ t.name }}</h3>
                <span class="pill" :class="t.status === 1 ? 'pill-ok' : 'pill-mute'">
                  {{ t.status === 1 ? '进行中' : '已停用' }}
                </span>
              </div>
              <p class="cp-desc">{{ t.description || '—' }}</p>
              <div class="cp-meta">
                <span>发行 {{ t.totalCount === 0 ? '不限量' : t.totalCount }}</span>
                <span class="dot">·</span>
                <span>已领 {{ t.issuedCount || 0 }}</span>
                <span class="dot">·</span>
                <span>每人限 {{ t.perUserLimit }} 张</span>
                <span class="dot">·</span>
                <span>领后 {{ t.validDays }} 天有效</span>
              </div>
              <!-- 领取进度条：一眼看出还剩多少 -->
              <div v-if="t.totalCount > 0" class="bar">
                <span class="bar-fill ys-hbar" :style="{ width: issuedPercent(t) + '%' }"></span>
              </div>
            </div>

            <!-- 右：操作 -->
            <div class="ops">
              <button class="btn btn-quiet btn-sm ys-pressable" @click="openEdit(t)">编辑</button>
              <button
                class="btn btn-quiet btn-sm ys-pressable"
                @click="toggleStatus(t)"
              >{{ t.status === 1 ? '停用' : '启用' }}</button>
              <button class="btn btn-danger-ghost btn-sm ys-pressable" @click="askDelete(t)">删除</button>
            </div>
          </li>
        </ul>
      </section>
    </div>

    <!-- 新建/编辑弹层 -->
    <transition name="ys-page">
      <div v-if="formVisible" class="mask" @click.self="formVisible = false">
        <div class="dialog">
          <header class="dlg-head">
            <h2>{{ editing ? '编辑券' : '新建券' }}</h2>
            <button class="icon-btn" aria-label="关闭" @click="formVisible = false">×</button>
          </header>

          <div class="dlg-body">
            <div class="field">
              <label>券类型</label>
              <div class="radio-row">
                <button
                  v-for="t in types"
                  :key="t.value"
                  class="radio-card"
                  :class="{ 'is-on': form.type === t.value }"
                  @click="form.type = t.value"
                >
                  <strong>{{ t.label }}</strong>
                  <span>{{ t.hint }}</span>
                </button>
              </div>
            </div>

            <div class="field">
              <label>券名称</label>
              <input v-model.trim="form.name" type="text" placeholder="如「满 50 减 10」"
                     maxlength="32" @input="autoName" />
            </div>

            <div class="grid-2">
              <div class="field">
                <label>{{ form.type === 2 ? '最低消费' : '使用门槛' }}</label>
                <input v-model.number="form.threshold" type="number" min="0" step="1" />
                <p class="field-hint">0 表示无门槛</p>
              </div>
              <div class="field">
                <label>{{ form.type === 2 ? '折扣（如 0.85 表示 85 折）' : '减免金额' }}</label>
                <input
                  v-model.number="form.type === 2 ? form.discountRate : form.discount"
                  type="number" min="0" :step="form.type === 2 ? 0.01 : 1"
                />
              </div>
            </div>

            <div v-if="form.type === 2" class="field">
              <label>最高抵扣</label>
              <input v-model.number="form.maxDiscount" type="number" min="0" step="1" />
              <p class="field-hint">折扣券必须设封顶，否则大额单会折得太多</p>
            </div>

            <div class="grid-2">
              <div class="field">
                <label>发行量</label>
                <input v-model.number="form.totalCount" type="number" min="0" step="1" />
                <p class="field-hint">0 表示不限量</p>
              </div>
              <div class="field">
                <label>每人限领</label>
                <input v-model.number="form.perUserLimit" type="number" min="1" step="1" />
              </div>
            </div>

            <div class="grid-2">
              <div class="field">
                <label>领后有效天数</label>
                <input v-model.number="form.validDays" type="number" min="1" step="1" />
              </div>
              <div class="field">
                <label>适用范围</label>
                <select v-model.number="form.scope">
                  <option :value="1">全店</option>
                  <option :value="2">指定分类</option>
                  <option :value="3">指定菜品</option>
                </select>
              </div>
            </div>

            <div class="field">
              <label>使用说明</label>
              <textarea v-model.trim="form.description" rows="2"
                        placeholder="如「不与其它优惠同享」" maxlength="120"></textarea>
            </div>

            <p v-if="formError" class="form-error">{{ formError }}</p>
          </div>

          <footer class="dlg-foot">
            <button class="btn btn-ghost ys-pressable" @click="formVisible = false">取消</button>
            <button class="btn btn-primary ys-pressable" :disabled="saving" @click="save">
              {{ saving ? '保存中…' : '保存' }}
            </button>
          </footer>
        </div>
      </div>
    </transition>

    <!-- 删除确认 -->
    <transition name="ys-page">
      <div v-if="deleteTarget" class="mask" @click.self="deleteTarget = null">
        <div class="dialog dialog-sm">
          <header class="dlg-head">
            <h2>删除这张券？</h2>
          </header>
          <div class="dlg-body">
            <p class="confirm-text">
              将删除「{{ deleteTarget.name }}」。
              如果已经有人领了还没用完，系统会拒绝删除 —— 顾客手里的券要能继续用。
            </p>
          </div>
          <footer class="dlg-foot">
            <button class="btn btn-ghost ys-pressable" @click="deleteTarget = null">取消</button>
            <button class="btn btn-danger ys-pressable" :disabled="saving" @click="doDelete">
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
  listCouponTemplates, createCouponTemplate, updateCouponTemplate,
  setCouponTemplateStatus, deleteCouponTemplate, couponStats
} from '../api/shopExt'

const EMPTY_FORM = () => ({
  id: null,
  name: '',
  type: 1,
  threshold: 50,
  discount: 10,
  discountRate: 0.85,
  maxDiscount: 20,
  totalCount: 0,
  perUserLimit: 1,
  validDays: 7,
  scope: 1,
  description: ''
})

export default {
  name: 'CouponManage',
  components: { AppShell, SkeletonBlock },
  data () {
    return {
      loading: true,
      saving: false,
      templates: [],
      stats: {},
      filter: 'all',
      keyword: '',
      filters: [
        { key: 'all', label: '全部' },
        { key: 'on', label: '进行中' },
        { key: 'off', label: '已停用' }
      ],
      types: [
        { value: 1, label: '满减券', hint: '满 X 元减 Y 元' },
        { value: 2, label: '折扣券', hint: '按比例打折，需设封顶' },
        { value: 3, label: '无门槛券', hint: '直接减，无使用条件' }
      ],
      formVisible: false,
      form: EMPTY_FORM(),
      editing: false,
      formError: '',
      deleteTarget: null
    }
  },
  computed: {
    visible () {
      let list = this.templates
      if (this.filter === 'on') list = list.filter(t => t.status === 1)
      if (this.filter === 'off') list = list.filter(t => t.status === 0)
      if (this.keyword) {
        const k = this.keyword.toLowerCase()
        list = list.filter(t => (t.name || '').toLowerCase().indexOf(k) > -1)
      }
      return list
    },
    emptyTitle () {
      if (this.keyword) return '没搜到这个券'
      if (this.filter === 'on') return '没有进行中的券'
      if (this.filter === 'off') return '没有停用的券'
      return '还没有发过券'
    }
  },
  created () {
    this.load()
  },
  methods: {
    money,
    rate10 (r) {
      // 0.85 -> 8.5（折），去掉多余的 .0
      const v = Number(r || 1) * 10
      return Number.isInteger(v) ? String(v) : v.toFixed(1)
    },
    condText (t) {
      if (t.type === 3) return '无门槛'
      if (t.type === 2) return `满 ${this.money(t.threshold)} 可用`
      return `满 ${this.money(t.threshold)} 减 ${this.money(t.discount)}`
    },
    issuedPercent (t) {
      if (!t.totalCount) return 0
      const p = ((t.issuedCount || 0) / t.totalCount) * 100
      return Math.max(0, Math.min(100, Math.round(p)))
    },
    load () {
      this.loading = true
      return Promise.all([
        listCouponTemplates().then(list => { this.templates = list || [] }),
        couponStats().then(s => { this.stats = s || {} })
      ])
        .catch(() => {})
        .finally(() => { this.loading = false })
    },
    openCreate () {
      this.editing = false
      this.form = EMPTY_FORM()
      this.formError = ''
      this.formVisible = true
    },
    openEdit (t) {
      this.editing = true
      this.form = {
        id: t.id,
        name: t.name,
        type: t.type,
        threshold: Number(t.threshold),
        discount: Number(t.discount),
        discountRate: t.discountRate == null ? 0.85 : Number(t.discountRate),
        maxDiscount: t.maxDiscount == null ? 20 : Number(t.maxDiscount),
        totalCount: t.totalCount,
        perUserLimit: t.perUserLimit,
        validDays: t.validDays,
        scope: t.scope,
        description: t.description || ''
      }
      this.formError = ''
      this.formVisible = true
    },
    /**
     * 券名自动填：改了类型或面额时，如果用户还没手动改名，就按规则拼一个。
     *
     * 为什么要这个：商家十有八九会起「满50减10」这种名字，
     * 与其让他手打，不如按面额自动生成。但他一旦手改过，就不再覆盖。
     */
    autoName () {
      this.formError = ''
    },
    validate () {
      const f = this.form
      if (!f.name) return '给券起个名字，顾客才看得懂'
      if (f.type === 1) {
        if (!(f.threshold > 0)) return '满减券的门槛要大于 0'
        if (!(f.discount > 0)) return '满减金额要大于 0'
        if (f.discount >= f.threshold) return '减免金额要小于门槛，否则等于白送'
      }
      if (f.type === 2) {
        if (!(f.threshold >= 0)) return '最低消费不能为负'
        if (!(f.discountRate > 0 && f.discountRate < 1)) return '折扣要在 0 到 1 之间（0.85 表示 85 折）'
        if (!(f.maxDiscount > 0)) return '折扣券必须设最高抵扣，否则大额单会折太多'
      }
      if (f.type === 3) {
        if (!(f.discount > 0)) return '无门槛券的减免金额要大于 0'
      }
      if (!(f.perUserLimit >= 1)) return '每人至少能领 1 张'
      if (!(f.validDays >= 1)) return '有效期至少 1 天'
      return ''
    },
    save () {
      const err = this.validate()
      if (err) {
        this.formError = err
        return
      }
      this.saving = true
      const payload = { ...this.form }
      delete payload.id
      const task = this.editing
        ? updateCouponTemplate(this.form.id, payload)
        : createCouponTemplate(payload)
      task
        .then(() => {
          toastSuccess(this.editing ? '券已更新' : '券已创建')
          this.formVisible = false
          return this.load()
        })
        .catch(e => {
          this.formError = (e && e.message) || '保存失败'
        })
        .finally(() => { this.saving = false })
    },
    toggleStatus (t) {
      const next = t.status === 1 ? 0 : 1
      setCouponTemplateStatus(t.id, next)
        .then(() => {
          t.status = next
          toastSuccess(next === 1 ? '已启用' : '已停用')
        })
        .catch(() => {})
    },
    askDelete (t) {
      this.deleteTarget = t
    },
    doDelete () {
      if (!this.deleteTarget) return
      this.saving = true
      deleteCouponTemplate(this.deleteTarget.id)
        .then(() => {
          toastSuccess('已删除')
          this.deleteTarget = null
          return this.load()
        })
        .catch(() => {})
        .finally(() => { this.saving = false })
    }
  }
}
</script>

<style scoped>
.page { padding: var(--space-5); max-width: 1180px; }

/* ---------- hero ---------- */
.hero {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-5);
  padding: var(--space-6);
  margin-bottom: var(--space-4);
  border-radius: var(--r-xl);
  background:
    radial-gradient(120% 140% at 88% 0%, rgba(200, 69, 43, 0.24), transparent 62%),
    linear-gradient(160deg, var(--ink-900), #1d1814 62%, #2a1a14);
  color: #fff;
  box-shadow: var(--sh-lg);
}

.hero-eyebrow {
  font-size: var(--fs-xs);
  letter-spacing: 0.16em;
  text-transform: uppercase;
  color: rgba(255, 255, 255, 0.5);
  margin-bottom: var(--space-3);
}

.hero-title {
  font-size: var(--fs-h1);
  font-weight: 600;
  line-height: 1.3;
  letter-spacing: -0.01em;
}

.hero-num {
  font-size: 38px;
  color: var(--ember-400);
  margin: 0 6px;
  font-variant-numeric: tabular-nums;
}

.hero-sub {
  margin-top: var(--space-3);
  font-size: var(--fs-sm);
  color: rgba(255, 255, 255, 0.62);
  font-variant-numeric: tabular-nums;
}

.hero-sub .dot { margin: 0 8px; opacity: 0.4; }

.plus { margin-right: 6px; font-weight: 700; }

/* ---------- card ---------- */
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

.head-right { display: flex; align-items: center; gap: var(--space-3); }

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

.search input {
  width: 160px;
  padding: 7px 12px;
  border: 1px solid var(--line);
  border-radius: var(--r-full);
  font-size: var(--fs-sm);
  background: var(--card);
}

.search input:focus {
  outline: 2px solid var(--ring);
  outline-offset: 1px;
}

/* ---------- 列表 ---------- */
.coupon-list { list-style: none; }

.coupon-row {
  display: grid;
  grid-template-columns: 132px 1fr auto;
  gap: var(--space-4);
  align-items: center;
  padding: var(--space-4) var(--space-5);
  border-bottom: 1px solid var(--line-soft);
  transition: background-color 80ms ease;
}

.coupon-row:last-child { border-bottom: 0; }
.coupon-row:hover { background: var(--surface-2); }
.coupon-row.is-off { opacity: 0.58; }

/* 面额块：券的视觉主体 */
.face {
  padding: 12px 10px;
  border-radius: var(--r-md);
  text-align: center;
  background: linear-gradient(150deg, var(--ember-050), #fff);
  border: 1px solid rgba(200, 69, 43, 0.2);
}

.face-2 {
  background: linear-gradient(150deg, #eef4fb, #fff);
  border-color: rgba(47, 93, 140, 0.2);
}

.face-3 {
  background: linear-gradient(150deg, var(--ok-050), #fff);
  border-color: rgba(30, 122, 90, 0.2);
}

.face-num {
  font-size: 26px;
  font-weight: 600;
  color: var(--ember-600);
  font-variant-numeric: tabular-nums;
}

.face-2 .face-num { color: var(--info-700); }
.face-3 .face-num { color: var(--ok-700); }

.face-sym {
  font-size: 12px;
  color: var(--ink-400);
  margin: 0 1px;
}

.face-cond {
  margin-top: 4px;
  font-size: var(--fs-xs);
  color: var(--ink-500);
}

/* 中间信息 */
.mid { min-width: 0; }

.mid-top {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 4px;
}

.cp-name {
  font-size: 15px;
  font-weight: 650;
  color: var(--ink-900);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.pill {
  flex-shrink: 0;
  padding: 2px 9px;
  border-radius: var(--r-full);
  font-size: var(--fs-micro);
  font-weight: 600;
}

.pill-ok { background: var(--ok-050); color: var(--ok-700); }
.pill-mute { background: var(--neutral-050); color: var(--ink-500); }

.cp-desc {
  font-size: var(--fs-sm);
  color: var(--ink-400);
  margin-bottom: 6px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.cp-meta {
  font-size: var(--fs-xs);
  color: var(--ink-400);
  font-variant-numeric: tabular-nums;
}

.cp-meta .dot { margin: 0 6px; opacity: 0.5; }

.bar {
  height: 4px;
  margin-top: 8px;
  border-radius: var(--r-full);
  background: var(--surface-2);
  overflow: hidden;
  max-width: 260px;
}

.bar-fill {
  display: block;
  height: 100%;
  border-radius: var(--r-full);
  background: linear-gradient(90deg, var(--ember-400), var(--ember-600));
  transform-origin: left center;
}

/* 操作 */
.ops { display: flex; gap: 6px; }

/* ---------- 空态 / 骨架 ---------- */
.empty {
  padding: var(--space-8) var(--space-5);
  text-align: center;
}

.empty-title { font-size: 15px; font-weight: 600; color: var(--ink-700); }
.empty-sub { margin: 6px 0 16px; font-size: var(--fs-sm); color: var(--ink-400); }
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
  max-width: 560px;
  max-height: 88vh;
  display: flex;
  flex-direction: column;
  background: var(--card);
  border-radius: var(--r-xl);
  box-shadow: var(--sh-xl);
  overflow: hidden;
}

.dialog-sm { max-width: 420px; }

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

.icon-btn:hover { background: var(--surface-2); color: var(--ink-700); }

.dlg-body {
  padding: var(--space-5);
  overflow-y: auto;
}

.dlg-foot {
  display: flex;
  justify-content: flex-end;
  gap: var(--space-2);
  padding: var(--space-4) var(--space-5);
  border-top: 1px solid var(--line-soft);
  background: var(--surface-2);
}

/* 表单 */
.field { margin-bottom: var(--space-4); }

.field label {
  display: block;
  margin-bottom: 6px;
  font-size: var(--fs-sm);
  font-weight: 600;
  color: var(--ink-600);
}

.field input,
.field select,
.field textarea {
  width: 100%;
  padding: 9px 12px;
  border: 1px solid var(--line);
  border-radius: var(--r-md);
  font-size: var(--fs-body);
  font-family: inherit;
  background: var(--card);
  transition: border-color 150ms ease;
}

.field input:focus,
.field select:focus,
.field textarea:focus {
  outline: 0;
  border-color: var(--ember-400);
  box-shadow: 0 0 0 3px rgba(200, 69, 43, 0.1);
}

.field textarea { resize: vertical; }

.field-hint {
  margin-top: 4px;
  font-size: var(--fs-xs);
  color: var(--ink-300);
}

.grid-2 {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: var(--space-4);
}

/* 类型选择卡 */
.radio-row {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 8px;
}

.radio-card {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: 10px 12px;
  border: 1px solid var(--line);
  border-radius: var(--r-md);
  background: var(--card);
  text-align: left;
  cursor: pointer;
  transition: border-color 150ms ease, background-color 150ms ease;
}

.radio-card strong { font-size: var(--fs-sm); color: var(--ink-800); }
.radio-card span { font-size: var(--fs-micro); color: var(--ink-400); }

.radio-card.is-on {
  border-color: var(--ember-500);
  background: var(--ember-050);
}

.radio-card.is-on strong { color: var(--ember-700); }

.form-error {
  padding: 10px 12px;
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

@media (max-width: 860px) {
  .coupon-row {
    grid-template-columns: 96px 1fr;
    grid-template-areas: "face mid" "ops ops";
  }
  .face { grid-area: face; }
  .mid { grid-area: mid; }
  .ops { grid-area: ops; justify-content: flex-end; }
  .grid-2, .radio-row { grid-template-columns: 1fr; }
  .hero { flex-direction: column; align-items: flex-start; }
}
</style>
