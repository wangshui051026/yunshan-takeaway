<template>
  <AppShell>
    <div class="page">
      <!-- 控制带：套餐规模 + 平均省多少 -->
      <header class="hero">
        <span class="aura" aria-hidden="true"></span>

        <div class="hero-main">
          <p class="eyebrow">套餐管理</p>
          <div class="hero-num-row">
            <span class="hero-num">{{ onSaleCount }}</span>
            <div class="hero-num-side">
              <span class="hero-unit">个在售</span>
              <span class="hero-sub">
                共 {{ setmeals.length }} 个<span class="dot">·</span>停售 {{ offSaleCount }} 个
                <template v-if="avgDiscountText">
                  <span class="dot">·</span>平均省 ¥{{ avgDiscountText }}
                </template>
              </span>
            </div>
          </div>
        </div>

        <div class="hero-actions">
          <label class="search">
            <svg viewBox="0 0 24 24" width="15" height="15" fill="none" stroke="currentColor"
                 stroke-width="1.8" stroke-linecap="round">
              <circle cx="11" cy="11" r="6.5" />
              <path d="M16 16l4.5 4.5" />
            </svg>
            <input
              v-model="keyword"
              type="search"
              placeholder="搜套餐名"
              aria-label="搜索套餐"
            />
            <button v-if="keyword" class="search-clear" type="button" @click="keyword = ''">×</button>
          </label>

          <button class="btn-new" type="button" @click="openCreate">
            <svg viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor"
                 stroke-width="2" stroke-linecap="round">
              <path d="M12 5v14M5 12h14" />
            </svg>
            新增套餐
          </button>
        </div>
      </header>

      <!-- 分类分段 + 状态筛选 -->
      <div class="toolbar">
        <div class="chips" role="tablist" aria-label="按分类筛选">
          <button
            type="button"
            class="chip"
            :class="{ 'is-active': categoryId === null }"
            @click="categoryId = null"
          >
            全部<span class="chip-count">{{ setmeals.length }}</span>
          </button>
          <button
            v-for="c in categories"
            :key="c.id"
            type="button"
            class="chip"
            :class="{ 'is-active': categoryId === c.id }"
            @click="categoryId = c.id"
          >
            {{ c.name }}<span class="chip-count">{{ countByCategory(c.id) }}</span>
          </button>
        </div>

        <div class="seg-group" role="group" aria-label="按状态筛选">
          <button
            v-for="opt in statusOptions"
            :key="String(opt.value)"
            type="button"
            class="seg"
            :class="{ 'is-on': statusFilter === opt.value }"
            @click="statusFilter = opt.value"
          >{{ opt.label }}</button>
        </div>
      </div>

      <section class="board" aria-label="套餐列表">
        <div class="board-head">
          <span class="col-name">套餐</span>
          <span class="col-cat">分类</span>
          <span class="col-price">套餐价</span>
          <span class="col-save">比单点省</span>
          <span class="col-items">含菜品</span>
          <span class="col-sold">销量</span>
          <span class="col-status">状态</span>
          <span class="col-ops">操作</span>
        </div>

        <div v-if="loading" class="skeleton-rows">
          <div v-for="i in 4" :key="i" class="skeleton-row"></div>
        </div>

        <article
          v-for="(s, i) in filtered"
          v-else
          :key="s.id"
          class="row"
          :class="{ 'is-off': s.status === 0 }"
          :style="{ '--i': i }"
        >
          <div class="cell-name">
            <span class="thumb">
              <img v-if="s.image" :src="s.image" :alt="s.name" loading="lazy" />
              <span v-else class="thumb-fallback">{{ s.name.slice(0, 1) }}</span>
            </span>
            <div class="name-text">
              <strong>
                {{ s.name }}
                <span v-if="!isComplete(s)" class="warn-mark" title="套餐里有菜已停售或已删除">!</span>
              </strong>
              <small>{{ s.description || '暂无描述' }}</small>
            </div>
          </div>

          <div class="cell-cat">{{ s.categoryName || '未分类' }}</div>

          <div class="cell-price">
            <span class="cur">¥</span>{{ money(s.price) }}
            <small class="was">¥{{ money(s.originalPrice) }}</small>
          </div>

          <div class="cell-save">
            <span v-if="s.discount > 0" class="save-pill">省 ¥{{ money(s.discount) }}</span>
            <span v-else-if="s.discount === 0" class="muted">不省</span>
            <span v-else class="save-pill is-bad">贵了 ¥{{ money(-s.discount) }}</span>
          </div>

          <div class="cell-items">
            <button type="button" class="items-btn" @click="openEdit(s)">
              {{ s.dishKinds }} 道<span class="items-copies">/ {{ s.totalCopies }} 份</span>
            </button>
          </div>

          <div class="cell-sold">
            {{ s.soldCount }}<span class="unit">份</span>
          </div>

          <div class="cell-status">
            <button
              type="button"
              class="toggle"
              :class="{ 'is-on': s.status === 1 }"
              :aria-pressed="s.status === 1"
              :aria-label="(s.status === 1 ? '停售 ' : '起售 ') + s.name"
              :disabled="busyId === s.id"
              @click="toggleStatus(s)"
            >
              <span class="track"><span class="knob"></span></span>
              <span class="toggle-text">{{ s.status === 1 ? '在售' : '停售' }}</span>
            </button>
          </div>

          <div class="cell-ops">
            <button type="button" class="op" @click="openEdit(s)">编辑</button>
            <button type="button" class="op is-danger" @click="removeSetmeal(s)">删除</button>
          </div>
        </article>

        <div v-if="!loading && !filtered.length" class="empty">
          <p class="empty-title">{{ keyword ? '没搜到「' + keyword + '」' : '还没有套餐' }}</p>
          <p class="empty-sub">
            {{ keyword ? '换个词试试' : '组一个「三个菜 + 一份主食」的套餐，比单点便宜一点就好卖' }}
          </p>
          <button type="button" class="btn-ghost" @click="openCreate">新增套餐</button>
        </div>
      </section>

      <p class="foot-note">
        套餐价不能高于内含菜品合计 —— 比单点还贵的套餐，顾客一算就不点了；
        有进行中订单的套餐不能删，下架会让顾客端立刻看不到。
      </p>
    </div>

    <!-- ============ 编辑抽屉 ============ -->
    <transition name="fade">
      <div v-if="drawerOpen" class="mask" @click="closeDrawer"></div>
    </transition>

    <aside class="drawer" :class="{ 'is-open': drawerOpen }" aria-label="套餐编辑">
      <header class="drawer-head">
        <div>
          <p class="eyebrow">{{ form.id ? '编辑套餐' : '新增套餐' }}</p>
          <h2>{{ form.id ? form.name || '未命名' : '一个新套餐' }}</h2>
        </div>
        <button type="button" class="icon-close" aria-label="关闭" @click="closeDrawer">×</button>
      </header>

      <div class="drawer-body">
        <!-- 图片 -->
        <div class="form-item">
          <span class="label">套餐图片</span>
          <div class="uploader" :class="{ 'is-busy': uploading }" @click="pickFile">
            <img v-if="form.image" :src="form.image" alt="套餐图预览" class="upload-img" />
            <div v-else class="upload-hint">
              <svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor"
                   stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round">
                <path d="M12 16V4" /><path d="M7 9l5-5 5 5" />
                <path d="M4 16v3a1 1 0 0 0 1 1h14a1 1 0 0 0 1-1v-3" />
              </svg>
              <span>{{ uploading ? '上传中…' : '点击上传（jpg / png / webp，≤5MB）' }}</span>
            </div>
            <span v-if="form.image" class="upload-replace">点击更换</span>
          </div>
          <input ref="file" type="file" accept="image/jpeg,image/png,image/webp" class="file-input" @change="onFile" />
        </div>

        <div class="form-item">
          <label class="label" for="s-name">名称</label>
          <input id="s-name" v-model="form.name" class="input" maxlength="64" placeholder="例如：单人工作餐" />
        </div>

        <div class="form-row">
          <div class="form-item">
            <label class="label" for="s-cat">分类（套餐分类）</label>
            <select id="s-cat" v-model.number="form.categoryId" class="input">
              <option :value="0" disabled>请选择分类</option>
              <option v-for="c in categories" :key="c.id" :value="c.id">{{ c.name }}</option>
            </select>
          </div>
          <div class="form-item">
            <label class="label" for="s-price">套餐价（元）</label>
            <input id="s-price" v-model="form.price" class="input" inputmode="decimal" placeholder="0.00" />
          </div>
        </div>

        <div class="form-item">
          <span class="label">起售状态</span>
          <button
            type="button"
            class="toggle is-block"
            :class="{ 'is-on': form.status === 1 }"
            :aria-pressed="form.status === 1"
            @click="form.status = form.status === 1 ? 0 : 1"
          >
            <span class="track"><span class="knob"></span></span>
            <span class="toggle-text">{{ form.status === 1 ? '上架起售' : '先停售，稍后再开' }}</span>
          </button>
        </div>

        <div class="form-item">
          <label class="label" for="s-desc">描述</label>
          <input id="s-desc" v-model="form.description" class="input" maxlength="255"
                 placeholder="一句话讲清包含什么，例如：宫保鸡丁 + 米饭 + 紫菜蛋花汤" />
        </div>

        <!-- 内含菜品 -->
        <div class="form-item">
          <div class="picker-head">
            <span class="label">内含菜品</span>
            <button type="button" class="op" @click="pickerOpen = !pickerOpen">
              {{ pickerOpen ? '收起' : '＋ 选菜' }}
            </button>
          </div>
          <p class="hint">套餐里至少要有一道菜；同一道菜勾两次没意义，要两份请改份数。</p>

          <!-- 已选清单 -->
          <div v-if="form.dishes.length" class="picked">
            <div v-for="(item, idx) in form.dishes" :key="item.dishId" class="picked-row">
              <span class="picked-name">{{ item.name }}</span>
              <span class="picked-price">¥{{ money(item.price) }}</span>
              <div class="stepper is-small">
                <button type="button" class="step" :disabled="item.copies <= 1"
                        @click="changeCopies(item, -1)">−</button>
                <span class="step-num">{{ item.copies }}</span>
                <button type="button" class="step" :disabled="item.copies >= 99"
                        @click="changeCopies(item, 1)">＋</button>
              </div>
              <button type="button" class="op is-danger" @click="removeItem(idx)">移出</button>
            </div>
          </div>
          <p v-else class="hint is-quiet">还没选菜，点右上「＋ 选菜」。</p>

          <!-- 选菜面板 -->
          <div v-if="pickerOpen" class="picker">
            <input v-model="pickerKeyword" class="input" placeholder="搜菜品名" />
            <div class="picker-list">
              <button
                v-for="d in pickerCandidates"
                :key="d.id"
                type="button"
                class="picker-row"
                :class="{ 'is-picked': isPicked(d.id), 'is-off': d.status !== 1 }"
                @click="togglePick(d)"
              >
                <span class="pick-box" :class="{ 'is-on': isPicked(d.id) }"></span>
                <span class="pick-name">{{ d.name }}</span>
                <span v-if="d.status !== 1" class="pick-off">停售</span>
                <span class="pick-price">¥{{ money(d.price) }}</span>
              </button>
              <p v-if="!pickerCandidates.length" class="hint is-quiet">没有匹配的菜。</p>
            </div>
          </div>
        </div>

        <!-- 金额汇总 -->
        <div class="summary" :class="{ 'is-bad': priceGap > 0 }">
          <div class="summary-row">
            <span>单品合计</span>
            <strong>¥{{ money(originalPrice) }}</strong>
          </div>
          <div class="summary-row is-strong">
            <span>套餐价</span>
            <strong>¥{{ money(Number(form.price) || 0) }}</strong>
          </div>
          <div class="summary-row is-result">
            <span>{{ priceGap >= 0 ? '顾客省' : '比单点贵' }}</span>
            <strong>¥{{ money(Math.abs(priceGap)) }}</strong>
          </div>
          <p v-if="priceGap < 0" class="summary-warn">
            套餐价比单品合计高 ¥{{ money(-priceGap) }}，保存会被拒绝：套餐应该比单点便宜。
          </p>
        </div>
      </div>

      <footer class="drawer-foot">
        <span class="foot-hint">{{ form.id ? '改完记得保存' : '保存后顾客端立刻可见' }}</span>
        <div class="foot-actions">
          <button type="button" class="btn-ghost" @click="closeDrawer">取消</button>
          <button type="button" class="btn-primary" :disabled="saving" @click="save">
            {{ saving ? '保存中…' : '保存' }}
          </button>
        </div>
      </footer>
    </aside>
  </AppShell>
</template>

<script>
import AppShell from '../components/AppShell.vue'
import { money } from '../utils/format'
import { toastSuccess, toastError } from '../utils/toast'
import { listDishes, listCategories, uploadImage } from '../api/shopDish'
import {
  listSetmeals,
  createSetmeal,
  updateSetmeal,
  setSetmealStatus,
  deleteSetmeal
} from '../api/shopSetmeal'

const emptyForm = () => ({
  id: null,
  name: '',
  categoryId: 0,
  price: '',
  image: '',
  description: '',
  status: 1,
  dishes: []
})

export default {
  name: 'SetmealManage',
  components: { AppShell },
  data () {
    return {
      setmeals: [],
      categories: [],
      allDishes: [],
      keyword: '',
      categoryId: null,
      statusFilter: null,
      statusOptions: [
        { label: '不限', value: null },
        { label: '在售', value: 1 },
        { label: '停售', value: 0 }
      ],
      loading: true,
      busyId: null,
      drawerOpen: false,
      saving: false,
      uploading: false,
      pickerOpen: false,
      pickerKeyword: '',
      form: emptyForm()
    }
  },
  computed: {
    onSaleCount () {
      return this.setmeals.filter(s => s.status === 1).length
    },
    offSaleCount () {
      return this.setmeals.filter(s => s.status !== 1).length
    },
    avgDiscountText () {
      const onSale = this.setmeals.filter(s => s.status === 1 && s.discount > 0)
      if (!onSale.length) return ''
      const sum = onSale.reduce((acc, s) => acc + Number(s.discount), 0)
      return money(sum / onSale.length)
    },
    filtered () {
      const kw = this.keyword.trim()
      return this.setmeals.filter(s => {
        if (this.categoryId !== null && s.categoryId !== this.categoryId) return false
        if (this.statusFilter !== null && s.status !== this.statusFilter) return false
        if (kw && s.name.indexOf(kw) < 0) return false
        return true
      })
    },
    /** 单品合计（抽屉里实时算，与服务端同一公式：Σ 单价 × 份数） */
    originalPrice () {
      const sum = this.form.dishes.reduce(
        (acc, item) => acc + Number(item.price) * Number(item.copies), 0)
      return Math.round(sum * 100) / 100
    },
    /** 正数=顾客省，负数=套餐更贵（保存会被后端拒，前端先给出预警） */
    priceGap () {
      const price = Number(this.form.price) || 0
      return Math.round((this.originalPrice - price) * 100) / 100
    },
    pickerCandidates () {
      const kw = this.pickerKeyword.trim()
      const list = kw ? this.allDishes.filter(d => d.name.indexOf(kw) >= 0) : this.allDishes
      // 停售的也列出来但标灰：商家需要知道"我上次停售的那道菜还在套餐里"
      return list.slice(0, 60)
    }
  },
  created () {
    this.load()
  },
  methods: {
    money,

    async load () {
      this.loading = true
      try {
        const [setmeals, categories] = await Promise.all([
          listSetmeals(),
          listCategories(2)
        ])
        this.setmeals = setmeals || []
        this.categories = categories || []
      } catch (e) {
        // 请求层已提示
      } finally {
        this.loading = false
      }
    },

    /** 选菜面板需要全量菜品，推迟到第一次打开抽屉时才拉 */
    async ensureDishes () {
      if (this.allDishes.length) return
      try {
        const list = await listDishes()
        this.allDishes = (list || []).map(d => ({
          id: d.id,
          name: d.name,
          price: d.price,
          status: d.status
        }))
      } catch (e) {
        // 请求层已提示
      }
    },

    countByCategory (id) {
      return this.setmeals.filter(s => s.categoryId === id).length
    },

    /** 套餐里是否有菜已停售/已删（有就不完整，卖出去厨房要问） */
    isComplete (setmeal) {
      return (setmeal.dishes || []).every(item => item.dishAvailable !== false)
    },

    async toggleStatus (setmeal) {
      if (this.busyId) return
      this.busyId = setmeal.id
      const next = setmeal.status === 1 ? 0 : 1
      try {
        const updated = await setSetmealStatus(setmeal.id, next)
        setmeal.status = updated.status
        toastSuccess(next === 1 ? '已上架：' + setmeal.name : '已下架：' + setmeal.name)
      } catch (e) {
        // 失败保持原状态
      } finally {
        this.busyId = null
      }
    },

    removeSetmeal (setmeal) {
      const extra = setmeal.activeOrders > 0
        ? `（当前有 ${setmeal.activeOrders} 笔进行中订单，必须先处理完）`
        : ''
      if (!window.confirm(`删除「${setmeal.name}」？${extra}\n历史订单不受影响；顾客购物车里的该套餐会被清掉。`)) return
      deleteSetmeal(setmeal.id)
        .then(() => {
          this.setmeals = this.setmeals.filter(s => s.id !== setmeal.id)
          toastSuccess('已删除：' + setmeal.name)
        })
        .catch(() => {})
    },

    async openCreate () {
      this.form = emptyForm()
      if (this.categoryId !== null) {
        this.form.categoryId = this.categoryId
      } else if (this.categories.length) {
        this.form.categoryId = this.categories[0].id
      }
      this.pickerOpen = false
      this.pickerKeyword = ''
      this.drawerOpen = true
      await this.ensureDishes()
    },

    async openEdit (setmeal) {
      this.form = {
        id: setmeal.id,
        name: setmeal.name,
        categoryId: setmeal.categoryId,
        price: String(setmeal.price),
        image: setmeal.image || '',
        description: setmeal.description || '',
        status: setmeal.status,
        dishes: (setmeal.dishes || []).map(item => ({
          dishId: item.dishId,
          name: item.name,
          price: item.price,
          copies: item.copies
        }))
      }
      this.pickerOpen = false
      this.pickerKeyword = ''
      this.drawerOpen = true
      await this.ensureDishes()
    },

    closeDrawer () {
      if (this.saving) return
      this.drawerOpen = false
    },

    isPicked (dishId) {
      return this.form.dishes.some(item => item.dishId === dishId)
    },

    togglePick (dish) {
      const idx = this.form.dishes.findIndex(item => item.dishId === dish.id)
      if (idx >= 0) {
        this.form.dishes.splice(idx, 1)
        return
      }
      this.form.dishes.push({
        dishId: dish.id,
        name: dish.name,
        price: dish.price,
        copies: 1
      })
    },

    changeCopies (item, delta) {
      const next = Number(item.copies) + delta
      if (next < 1 || next > 99) return
      item.copies = next
    },

    removeItem (idx) {
      this.form.dishes.splice(idx, 1)
    },

    pickFile () {
      if (this.uploading) return
      this.$refs.file.click()
    },

    async onFile (e) {
      const file = e.target.files && e.target.files[0]
      e.target.value = ''
      if (!file) return
      this.uploading = true
      try {
        const result = await uploadImage(file)
        this.form.image = result.url
        toastSuccess('图片已上传')
      } catch (err) {
        // 提示由请求层给出
      } finally {
        this.uploading = false
      }
    },

    buildPayload () {
      const name = this.form.name.trim()
      if (!name) {
        toastError('请填写套餐名称')
        return null
      }
      const price = Number(this.form.price)
      if (!(price > 0)) {
        toastError('套餐价必须大于 0')
        return null
      }
      if (!this.form.categoryId) {
        toastError('请选择套餐分类')
        return null
      }
      if (!this.form.dishes.length) {
        toastError('套餐至少要包含一道菜')
        return null
      }
      // 前端先拦一次：后端也会拒（金额只信后端），但让商家在点保存前就看到
      if (this.priceGap < 0) {
        toastError(`套餐价比单品合计高 ¥${money(-this.priceGap)}，套餐应该比单点便宜`)
        return null
      }
      return {
        name,
        categoryId: this.form.categoryId,
        price,
        image: this.form.image || null,
        description: this.form.description.trim() || null,
        status: this.form.status,
        dishes: this.form.dishes.map(item => ({
          dishId: item.dishId,
          copies: Number(item.copies) || 1
        }))
      }
    },

    async save () {
      const payload = this.buildPayload()
      if (!payload || this.saving) return
      this.saving = true
      try {
        if (this.form.id) {
          await updateSetmeal(this.form.id, payload)
          toastSuccess('已保存')
        } else {
          await createSetmeal(payload)
          toastSuccess('已新增：' + payload.name)
        }
        this.drawerOpen = false
        await this.load()
      } catch (e) {
        // 请求层已提示，抽屉保持打开让用户改
      } finally {
        this.saving = false
      }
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

.hero .aura {
  position: absolute;
  right: -18%;
  top: -46%;
  width: 54%;
  aspect-ratio: 1;
  border-radius: 50%;
  background: radial-gradient(circle at 50% 50%, rgba(200, 69, 43, 0.34), transparent 66%);
  filter: blur(38px);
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
  font-size: clamp(44px, 5vw, 64px);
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
  gap: var(--space-3);
  flex-wrap: wrap;
}

.search {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  height: 38px;
  padding: 0 10px 0 12px;
  border-radius: var(--r-md);
  background: rgba(246, 241, 233, 0.08);
  color: rgba(246, 241, 233, 0.5);
  transition: background-color var(--dur-1) var(--ease-out-quart);
}

.search:focus-within {
  background: rgba(246, 241, 233, 0.14);
}

.search input {
  width: 148px;
  border: 0;
  background: transparent;
  color: #f6f1e9;
  font-size: 12.5px;
  outline: none;
}

.search input::placeholder {
  color: rgba(246, 241, 233, 0.34);
}

.search input::-webkit-search-cancel-button {
  display: none;
}

.search-clear {
  color: rgba(246, 241, 233, 0.5);
  font-size: 15px;
  line-height: 1;
}

.btn-new {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 38px;
  padding: 0 16px;
  border-radius: var(--r-md);
  background: linear-gradient(180deg, #dc6248, var(--ember-500) 62%, var(--ember-600));
  color: #fff;
  font-size: 12.5px;
  font-weight: 650;
  box-shadow: var(--sh-ember);
  transition: transform var(--dur-1) var(--ease-out-quart);
}

.btn-new:hover {
  transform: translateY(-1px);
}

.btn-new:active {
  transform: translateY(0);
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

.chips {
  display: flex;
  align-items: center;
  gap: 6px;
  overflow-x: auto;
  padding-bottom: 2px;
}

.chips::-webkit-scrollbar {
  height: 0;
}

.chip {
  flex: none;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 31px;
  padding: 0 13px;
  border-radius: var(--r-full);
  font-size: 12.5px;
  color: var(--ink-500);
  background: var(--card);
  box-shadow: inset 0 0 0 1px var(--line-soft);
  transition: color var(--dur-1) var(--ease-out-quart),
    background-color var(--dur-1) var(--ease-out-quart),
    box-shadow var(--dur-1) var(--ease-out-quart);
  white-space: nowrap;
}

.chip:hover {
  color: var(--ink-800);
  box-shadow: inset 0 0 0 1px var(--line-strong);
}

.chip.is-active {
  background: var(--ink-900);
  color: #f6f1e9;
  box-shadow: var(--sh-sm);
}

.chip-count {
  font-size: 10.5px;
  font-variant-numeric: tabular-nums;
  color: var(--ink-300);
}

.chip.is-active .chip-count {
  color: rgba(246, 241, 233, 0.6);
}

.seg-group {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  padding: 3px;
  border-radius: var(--r-full);
  background: var(--surface-2);
}

.seg {
  height: 26px;
  padding: 0 12px;
  border-radius: var(--r-full);
  font-size: 12px;
  color: var(--ink-500);
  transition: background-color var(--dur-1) var(--ease-out-quart), color var(--dur-1) var(--ease-out-quart);
}

.seg.is-on {
  background: var(--card);
  color: var(--ink-900);
  font-weight: 600;
  box-shadow: var(--sh-xs, 0 1px 2px rgba(20, 17, 14, 0.08));
}

/* ---------------- 列表 ---------------- */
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
  grid-template-columns: minmax(0, 2.4fr) 88px 110px minmax(0, 0.9fr) 92px 58px 92px 96px;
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
  min-height: 68px;
  padding-top: 12px;
  padding-bottom: 12px;
  border-bottom: 1px solid var(--line-soft);
  animation: row-in var(--duration-slow) var(--ease-smooth-out) both;
  animation-delay: calc(var(--i) * 24ms);
  transition: background-color var(--dur-1) var(--ease-out-quart);
}

.row:last-child {
  border-bottom: 0;
}

.row:hover {
  background: rgba(250, 247, 242, 0.7);
}

.row.is-off .cell-name strong,
.row.is-off .cell-price {
  color: var(--ink-400);
}

.row.is-off .thumb {
  filter: grayscale(0.85);
  opacity: 0.72;
}

@keyframes row-in {
  from {
    opacity: 0;
    transform: translateY(6px);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}

.cell-name {
  display: flex;
  align-items: center;
  gap: 11px;
  min-width: 0;
}

.thumb {
  flex: none;
  width: 44px;
  height: 44px;
  border-radius: 10px;
  overflow: hidden;
  background: var(--surface-2);
  display: grid;
  place-items: center;
  box-shadow: inset 0 0 0 1px rgba(20, 17, 14, 0.05);
}

.thumb img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.thumb-fallback {
  font-family: var(--font-serif);
  font-size: 17px;
  color: var(--ink-300);
}

.name-text {
  display: flex;
  flex-direction: column;
  gap: 3px;
  min-width: 0;
}

.name-text strong {
  display: flex;
  align-items: center;
  gap: 5px;
  font-size: 13.5px;
  font-weight: 620;
  color: var(--ink-900);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

/* 套餐里有菜停售/已删：一个安静的警示，不弹窗（商家自己也没法立刻修） */
.warn-mark {
  flex: none;
  display: inline-grid;
  place-items: center;
  width: 15px;
  height: 15px;
  border-radius: var(--r-full);
  background: var(--danger-050, #fdecea);
  color: var(--danger-600, #c0392b);
  font-size: 10px;
  font-weight: 700;
}

.name-text small {
  font-size: 11.5px;
  color: var(--ink-400);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.cell-cat {
  font-size: 12px;
  color: var(--ink-500);
}

.cell-price {
  display: flex;
  align-items: baseline;
  gap: 5px;
  font-size: 14px;
  font-weight: 640;
  color: var(--ink-900);
  font-variant-numeric: tabular-nums;
}

.cell-price .cur {
  font-size: 10.5px;
  font-weight: 500;
  color: var(--ink-400);
}

/* 划线原价：只做参考，不能抢套餐价的视觉权重 */
.cell-price .was {
  font-size: 10.5px;
  font-weight: 400;
  color: var(--ink-300);
  text-decoration: line-through;
}

.save-pill {
  display: inline-block;
  padding: 2px 8px;
  border-radius: var(--r-full);
  background: var(--ok-050, #e8f5ef);
  color: var(--ok-700, #1e7a5a);
  font-size: 11px;
  font-weight: 620;
  font-variant-numeric: tabular-nums;
}

.save-pill.is-bad {
  background: var(--danger-050, #fdecea);
  color: var(--danger-600, #c0392b);
}

.items-btn {
  display: inline-flex;
  align-items: baseline;
  gap: 4px;
  padding: 3px 9px;
  border-radius: var(--r-full);
  background: var(--surface-2);
  font-size: 12px;
  color: var(--ink-700);
  font-variant-numeric: tabular-nums;
  transition: background-color var(--dur-1) var(--ease-out-quart);
}

.items-btn:hover {
  background: var(--ember-050);
  color: var(--ember-700);
}

.items-copies {
  font-size: 10.5px;
  color: var(--ink-400);
}

.muted {
  color: var(--ink-300);
  font-size: 12px;
}

.cell-sold {
  font-size: 13px;
  color: var(--ink-700);
  font-variant-numeric: tabular-nums;
}

.cell-sold .unit {
  margin-left: 2px;
  font-size: 10.5px;
  color: var(--ink-400);
}

/* 开关 */
.toggle {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  font-size: 11.5px;
  color: var(--ink-400);
}

.toggle .track {
  position: relative;
  width: 30px;
  height: 17px;
  border-radius: var(--r-full);
  background: var(--line-strong);
  transition: background-color var(--dur-2) var(--ease-out-quart);
}

.toggle .knob {
  position: absolute;
  top: 2px;
  left: 2px;
  width: 13px;
  height: 13px;
  border-radius: var(--r-full);
  background: #fff;
  box-shadow: 0 1px 2px rgba(20, 17, 14, 0.2);
  transition: transform var(--dur-2) var(--ease-smooth-out);
}

.toggle.is-on .track {
  background: var(--ok-600, #1e7a5a);
}

.toggle.is-on .knob {
  transform: translateX(13px);
}

.toggle.is-on .toggle-text {
  color: var(--ok-700, #1e7a5a);
}

.toggle:disabled {
  opacity: 0.55;
}

.toggle.is-block {
  justify-content: flex-start;
  height: 38px;
  padding: 0 11px;
  border-radius: var(--r-md);
  background: var(--surface);
  box-shadow: inset 0 0 0 1px var(--line);
}

.cell-ops {
  display: flex;
  align-items: center;
  gap: 4px;
  justify-content: flex-end;
}

.op {
  height: 26px;
  padding: 0 9px;
  border-radius: var(--r-sm);
  font-size: 11.5px;
  color: var(--ink-500);
  transition: background-color var(--dur-1) var(--ease-out-quart), color var(--dur-1) var(--ease-out-quart);
}

.op:hover {
  background: var(--surface-2);
  color: var(--ink-900);
}

.op.is-danger:hover {
  background: var(--danger-050, #fdecea);
  color: var(--danger-600, #c0392b);
}

/* 骨架 / 空态 */
.skeleton-rows {
  padding: var(--space-3) var(--space-4);
}

.skeleton-row {
  height: 44px;
  margin-bottom: 10px;
  border-radius: var(--r-md);
  background: linear-gradient(90deg, var(--surface-2) 25%, var(--surface) 50%, var(--surface-2) 75%);
  background-size: 200% 100%;
  animation: shimmer 1.4s infinite linear;
}

@keyframes shimmer {
  from { background-position: 200% 0; }
  to { background-position: -200% 0; }
}

.empty {
  padding: var(--space-7) var(--space-4);
  text-align: center;
}

.empty-title {
  font-family: var(--font-serif);
  font-size: 16px;
  color: var(--ink-800);
}

.empty-sub {
  margin-top: 6px;
  font-size: 12px;
  color: var(--ink-400);
}

.empty .btn-ghost {
  margin-top: var(--space-4);
}

.foot-note {
  margin-top: var(--space-4);
  font-size: 11.5px;
  color: var(--ink-400);
  text-align: center;
  line-height: 1.7;
}

/* ---------------- 抽屉 ---------------- */
.mask {
  position: fixed;
  inset: 0;
  background: rgba(20, 17, 14, 0.42);
  backdrop-filter: blur(2px);
  z-index: var(--z-backdrop);
}

.drawer {
  position: fixed;
  top: 0;
  right: 0;
  bottom: 0;
  width: min(560px, 100vw);
  display: flex;
  flex-direction: column;
  background: var(--card);
  box-shadow: -18px 0 48px -24px rgba(20, 17, 14, 0.5);
  z-index: var(--z-drawer);
  transform: translateX(100%);
  transition: transform var(--duration-very-slow) var(--ease-smooth-out);
}

.drawer.is-open {
  transform: translateX(0);
}

.drawer-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-3);
  padding: var(--space-5) var(--space-5) var(--space-3);
  border-bottom: 1px solid var(--line-soft);
}

.drawer-head .eyebrow {
  color: var(--ember-600);
}

.drawer-head h2 {
  margin-top: 4px;
  font-family: var(--font-serif);
  font-size: 21px;
  letter-spacing: -0.01em;
  color: var(--ink-900);
}

.icon-close {
  flex: none;
  width: 30px;
  height: 30px;
  border-radius: var(--r-sm);
  font-size: 19px;
  line-height: 1;
  color: var(--ink-400);
}

.icon-close:hover {
  background: var(--surface-2);
  color: var(--ink-800);
}

.drawer-body {
  flex: 1;
  overflow-y: auto;
  padding: var(--space-4) var(--space-5) var(--space-6);
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}

/* 滚动容器是列 flex 时，子项默认 flex-shrink:1 会被压扁（上传框曾被压成一条线） */
.drawer-body > * {
  flex: none;
}

.form-item {
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-width: 0;
}

.form-row {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 1fr);
  gap: var(--space-4);
}

.label {
  font-size: 11.5px;
  letter-spacing: 0.04em;
  color: var(--ink-500);
}

.input {
  height: 38px;
  padding: 0 11px;
  border: 0;
  border-radius: var(--r-md);
  background: var(--surface);
  box-shadow: inset 0 0 0 1px var(--line);
  font-size: 13px;
  color: var(--ink-900);
  outline: none;
  transition: box-shadow var(--dur-1) var(--ease-out-quart), background-color var(--dur-1) var(--ease-out-quart);
}

.input:focus {
  background: var(--card);
  box-shadow: inset 0 0 0 1px var(--ember-500), 0 0 0 3px rgba(200, 69, 43, 0.12);
}

select.input {
  appearance: none;
  background-image: linear-gradient(45deg, transparent 50%, var(--ink-400) 50%),
    linear-gradient(135deg, var(--ink-400) 50%, transparent 50%);
  background-position: calc(100% - 15px) 16px, calc(100% - 10px) 16px;
  background-size: 5px 5px;
  background-repeat: no-repeat;
  cursor: pointer;
}

.hint {
  font-size: 11px;
  line-height: 1.6;
  color: var(--ink-400);
}

.hint.is-quiet {
  color: var(--ink-300);
}

/* 图片上传 */
.uploader {
  position: relative;
  flex: none;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  min-height: 148px;
  border-radius: var(--r-md);
  background: var(--surface-2);
  box-shadow: inset 0 0 0 1px var(--line-soft);
  border: 1px dashed var(--line-strong);
  cursor: pointer;
  overflow: hidden;
  transition: border-color var(--dur-1) var(--ease-out-quart), background-color var(--dur-1) var(--ease-out-quart);
}

.uploader:hover {
  border-color: var(--ember-400);
  background: var(--ember-050);
}

.uploader.is-busy {
  pointer-events: none;
  opacity: 0.7;
}

.upload-img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.upload-hint {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 7px;
  font-size: 11.5px;
  color: var(--ink-400);
}

.upload-replace {
  position: absolute;
  right: 8px;
  bottom: 8px;
  padding: 3px 9px;
  border-radius: var(--r-full);
  background: rgba(20, 17, 14, 0.66);
  color: #f6f1e9;
  font-size: 10.5px;
}

.file-input {
  display: none;
}

/* 内含菜品：已选清单 */
.picker-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.picked {
  display: flex;
  flex-direction: column;
  gap: 6px;
  margin-top: 4px;
}

.picked-row {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 62px 92px 46px;
  align-items: center;
  gap: 8px;
  padding: 7px 10px;
  border-radius: var(--r-md);
  background: var(--surface);
  box-shadow: inset 0 0 0 1px var(--line-soft);
}

.picked-name {
  font-size: 12.5px;
  color: var(--ink-900);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.picked-price {
  font-size: 11.5px;
  color: var(--ink-400);
  font-variant-numeric: tabular-nums;
}

/* 份数步进器 */
.stepper {
  display: inline-flex;
  align-items: center;
  justify-content: space-between;
  height: 28px;
  padding: 0 4px;
  border-radius: var(--r-full);
  background: var(--surface-2);
  box-shadow: inset 0 0 0 1px var(--line-soft);
}

.stepper.is-small {
  height: 26px;
}

.step {
  width: 22px;
  height: 22px;
  border-radius: var(--r-full);
  font-size: 14px;
  line-height: 1;
  color: var(--ink-600);
}

.step:disabled {
  color: var(--ink-300);
}

.step:not(:disabled):hover {
  background: var(--card);
  color: var(--ink-900);
}

.step-num {
  min-width: 20px;
  text-align: center;
  font-size: 12px;
  font-variant-numeric: tabular-nums;
  color: var(--ink-900);
}

/* 选菜面板 */
.picker {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-top: 4px;
  padding: 10px;
  border-radius: var(--r-md);
  background: var(--surface-2);
}

.picker-list {
  max-height: 240px;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.picker-row {
  display: grid;
  grid-template-columns: 16px minmax(0, 1fr) auto 60px;
  align-items: center;
  gap: 8px;
  height: 32px;
  padding: 0 8px;
  border-radius: var(--r-sm);
  font-size: 12.5px;
  color: var(--ink-700);
  text-align: left;
  transition: background-color var(--dur-1) var(--ease-out-quart);
}

.picker-row:hover {
  background: var(--card);
}

.picker-row.is-picked {
  background: var(--ember-050);
  color: var(--ember-800, #8f2f18);
}

.picker-row.is-off {
  color: var(--ink-400);
}

.pick-box {
  width: 14px;
  height: 14px;
  border-radius: 4px;
  box-shadow: inset 0 0 0 1px var(--line-strong);
}

.pick-box.is-on {
  background: var(--ember-500);
  box-shadow: inset 0 0 0 1px var(--ember-600);
}

.pick-name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.pick-off {
  font-size: 10px;
  color: var(--ink-300);
  border: 1px solid var(--line);
  border-radius: var(--r-full);
  padding: 0 5px;
}

.pick-price {
  text-align: right;
  font-size: 11.5px;
  color: var(--ink-400);
  font-variant-numeric: tabular-nums;
}

/* 金额汇总：抽屉里最重要的一块，贴着保存按钮上方 */
.summary {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: var(--space-3) var(--space-4);
  border-radius: var(--r-md);
  background: var(--surface-2);
  box-shadow: inset 0 0 0 1px var(--line-soft);
}

.summary-row {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  font-size: 12px;
  color: var(--ink-500);
}

.summary-row strong {
  font-variant-numeric: tabular-nums;
  color: var(--ink-800);
  font-weight: 620;
}

.summary-row.is-strong strong {
  font-size: 14px;
  color: var(--ink-900);
}

.summary-row.is-result {
  padding-top: 6px;
  border-top: 1px dashed var(--line);
  font-size: 12.5px;
}

.summary-row.is-result strong {
  font-size: 15px;
  color: var(--ok-700, #1e7a5a);
}

.summary.is-bad .summary-row.is-result strong {
  color: var(--danger-600, #c0392b);
}

.summary-warn {
  font-size: 11px;
  line-height: 1.6;
  color: var(--danger-600, #c0392b);
}

/* 抽屉底栏 */
.drawer-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  padding: var(--space-3) var(--space-5);
  border-top: 1px solid var(--line-soft);
  background: var(--surface);
}

.foot-hint {
  font-size: 11px;
  color: var(--ink-400);
}

.foot-actions {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.btn-ghost {
  height: 38px;
  padding: 0 16px;
  border-radius: var(--r-md);
  box-shadow: inset 0 0 0 1px var(--line);
  font-size: 12.5px;
  color: var(--ink-600);
  transition: background-color var(--dur-1) var(--ease-out-quart);
}

.btn-ghost:hover {
  background: var(--surface-2);
}

.btn-primary {
  height: 38px;
  padding: 0 20px;
  border-radius: var(--r-md);
  background: linear-gradient(180deg, #dc6248, var(--ember-500) 62%, var(--ember-600));
  color: #fff;
  font-size: 12.5px;
  font-weight: 650;
  box-shadow: var(--sh-ember);
  transition: transform var(--dur-1) var(--ease-out-quart);
}

.btn-primary:disabled {
  opacity: 0.6;
}

.fade-enter-active,
.fade-leave-active {
  transition: opacity var(--dur-2) var(--ease-out-quart);
}

.fade-enter,
.fade-leave-to {
  opacity: 0;
}

/* ---------------- 窄屏 ---------------- */
@media (max-width: 1100px) {
  .board-head,
  .row {
    grid-template-columns: minmax(0, 2.2fr) 82px 100px 80px 78px 92px 96px;
  }

  /* 窄一点先藏「销量」：商家最常看的是价格、省多少、状态 */
  .col-sold,
  .cell-sold {
    display: none;
  }
}

@media (max-width: 1040px) {
  .board-head {
    display: none;
  }

  .row {
    display: grid;
    grid-template-columns: auto auto minmax(0, 1fr) auto;
    grid-template-areas:
      'name name name name'
      'cat price save items'
      'status status ops ops';
    align-items: center;
    gap: 8px 12px;
    padding: var(--space-4);
  }

  .cell-name { grid-area: name; }
  .cell-cat { grid-area: cat; }
  .cell-price { grid-area: price; }
  .cell-save { grid-area: save; }
  .cell-items { grid-area: items; justify-self: end; }
  .cell-sold { grid-area: sold; display: none; }
  .cell-status { grid-area: status; }
  .cell-ops { grid-area: ops; justify-self: end; }
}

@media (max-width: 860px) {
  .page {
    padding: var(--space-4);
  }

  .hero {
    flex-direction: column;
    align-items: stretch;
    gap: var(--space-4);
    padding: var(--space-5);
  }

  .hero-actions {
    justify-content: space-between;
  }

  .search {
    flex: 1;
  }

  .search input {
    width: 100%;
  }
}

@media (max-width: 640px) {
  .page {
    padding-bottom: 88px;
  }

  .form-row {
    grid-template-columns: minmax(0, 1fr);
  }

  .drawer {
    width: 100vw;
  }

  .seg-group {
    display: none;
  }

  .picked-row {
    grid-template-columns: minmax(0, 1fr) 92px 46px;
    row-gap: 6px;
  }

  .picked-price {
    display: none;
  }
}
</style>
