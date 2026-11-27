<template>
  <AppShell>
    <div class="page">
      <!-- 控制带：一眼看到「菜单规模」，右上是搜与新增 -->
      <header class="hero">
        <span class="aura" aria-hidden="true"></span>

        <div class="hero-main">
          <p class="eyebrow">菜单管理</p>
          <div class="hero-num-row">
            <span class="hero-num">{{ onSaleCount }}</span>
            <div class="hero-num-side">
              <span class="hero-unit">道在售</span>
              <span class="hero-sub">
                共 {{ dishes.length }} 道<span class="dot">·</span>停售 {{ offSaleCount }} 道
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
              placeholder="搜菜品名"
              aria-label="搜索菜品"
            />
            <button v-if="keyword" class="search-clear" type="button" @click="keyword = ''">×</button>
          </label>

          <button class="btn-new" type="button" @click="openCreate">
            <svg viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor"
                 stroke-width="2" stroke-linecap="round">
              <path d="M12 5v14M5 12h14" />
            </svg>
            新增菜品
          </button>
        </div>
      </header>

      <!-- 分类分段控件 + 上下架筛选 -->
      <div class="toolbar">
        <div class="chips" role="tablist" aria-label="按分类筛选">
          <button
            type="button"
            class="chip"
            :class="{ 'is-active': categoryId === null }"
            @click="categoryId = null"
          >
            全部<span class="chip-count">{{ dishes.length }}</span>
          </button>
          <button
            v-for="c in categories"
            :key="c.id"
            type="button"
            class="chip"
            :class="{ 'is-active': categoryId === c.id }"
            @click="categoryId = c.id"
          >
            {{ c.name }}<span class="chip-count">{{ c.dishCount }}</span>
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

      <!-- 列表：桌面是表格，窄屏自动变卡片 -->
      <section class="board" aria-label="菜品列表">
        <div class="board-head">
          <span class="col-name">菜品</span>
          <span class="col-cat">分类</span>
          <span class="col-price">价格</span>
          <span class="col-flavor">规格</span>
          <span class="col-sold">销量</span>
          <span class="col-status">状态</span>
          <span class="col-ops">操作</span>
        </div>

        <div v-if="loading" class="skeleton-rows">
          <div v-for="i in 5" :key="i" class="skeleton-row"></div>
        </div>

        <article
          v-for="(d, i) in filtered"
          v-else
          :key="d.id"
          class="row"
          :class="{ 'is-off': d.status === 0 }"
          :style="{ '--i': i }"
        >
          <div class="cell-name">
            <span class="thumb">
              <img v-if="d.image" :src="d.image" :alt="d.name" loading="lazy" />
              <span v-else class="thumb-fallback">{{ d.name.slice(0, 1) }}</span>
            </span>
            <div class="name-text">
              <strong>{{ d.name }}</strong>
              <small>{{ d.description || '暂无描述' }}</small>
            </div>
          </div>

          <div class="cell-cat">{{ d.categoryName || '未分类' }}</div>

          <div class="cell-price">
            <span class="cur">¥</span>{{ money(d.price) }}
          </div>

          <div class="cell-flavor">
            <template v-if="d.flavors.length">
              <span v-for="g in d.flavors" :key="g.name" class="pill" :title="g.values.join(' / ')">
                {{ g.name }} · {{ g.values.length }} 选
              </span>
            </template>
            <span v-else class="muted">—</span>
          </div>

          <div class="cell-sold">
            {{ d.soldCount }}<span class="unit">份</span>
          </div>

          <div class="cell-status">
            <button
              type="button"
              class="toggle"
              :class="{ 'is-on': d.status === 1 }"
              :aria-pressed="d.status === 1"
              :aria-label="(d.status === 1 ? '停售 ' : '起售 ') + d.name"
              :disabled="busyId === d.id"
              @click="toggleStatus(d)"
            >
              <span class="track"><span class="knob"></span></span>
              <span class="toggle-text">{{ d.status === 1 ? '在售' : '停售' }}</span>
            </button>
          </div>

          <div class="cell-ops">
            <button type="button" class="op" @click="openEdit(d)">编辑</button>
            <button type="button" class="op is-danger" @click="removeDish(d)">删除</button>
          </div>
        </article>

        <div v-if="!loading && !filtered.length" class="empty">
          <p class="empty-title">{{ keyword ? '没搜到「' + keyword + '」' : '这个分类下还没有菜' }}</p>
          <p class="empty-sub">{{ keyword ? '换个词试试，或者新建一道' : '先加一道菜，菜单才算开张' }}</p>
          <button type="button" class="btn-ghost" @click="openCreate">新增菜品</button>
        </div>
      </section>

      <p class="foot-note">
        下架不清数据 —— 顾客端菜单立刻消失，历史订单与评价都还在；有进行中订单的菜不能删。
      </p>
    </div>

    <!-- ============ 编辑抽屉 ============ -->
    <transition name="fade">
      <div v-if="drawerOpen" class="mask" @click="closeDrawer"></div>
    </transition>

    <aside class="drawer" :class="{ 'is-open': drawerOpen }" aria-label="菜品编辑">
      <header class="drawer-head">
        <div>
          <p class="eyebrow">{{ form.id ? '编辑菜品' : '新增菜品' }}</p>
          <h2>{{ form.id ? form.name || '未命名' : '一道新菜' }}</h2>
        </div>
        <button type="button" class="icon-close" aria-label="关闭" @click="closeDrawer">×</button>
      </header>

      <div class="drawer-body">
        <!-- 图片 -->
        <div class="form-item">
          <span class="label">菜品图片</span>
          <div class="uploader" :class="{ 'is-busy': uploading }" @click="pickFile">
            <img v-if="form.image" :src="form.image" alt="菜品图预览" class="upload-img" />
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
          <label class="label" for="f-name">名称</label>
          <input id="f-name" v-model="form.name" class="input" maxlength="64" placeholder="例如：宫保鸡丁" />
        </div>

        <div class="form-row">
          <div class="form-item">
            <label class="label" for="f-cat">分类</label>
            <select id="f-cat" v-model.number="form.categoryId" class="input">
              <option :value="0" disabled>请选择分类</option>
              <option v-for="c in categories" :key="c.id" :value="c.id">{{ c.name }}</option>
            </select>
          </div>
          <div class="form-item">
            <label class="label" for="f-price">价格（元）</label>
            <input id="f-price" v-model="form.price" class="input" inputmode="decimal" placeholder="0.00" />
          </div>
        </div>

        <div class="form-row">
          <div class="form-item">
            <label class="label" for="f-sort">排序（小的在前）</label>
            <input id="f-sort" v-model.number="form.sort" class="input" inputmode="numeric" />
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
        </div>

        <div class="form-item">
          <label class="label" for="f-desc">描述</label>
          <input id="f-desc" v-model="form.description" class="input" maxlength="255" placeholder="一句话讲清口味，例如：花生米脆，微辣回甜" />
        </div>

        <!-- 口味 -->
        <div class="form-item">
          <div class="flavor-head">
            <span class="label">口味 / 规格</span>
            <button type="button" class="op" @click="addFlavor">＋ 加一组</button>
          </div>
          <p class="hint">用户下单前必须选的口味，名字带「忌口」的那组按选填处理。</p>

          <div v-for="(g, gi) in form.flavors" :key="gi" class="flavor-group">
            <input v-model="g.name" class="input is-group-name" maxlength="32" placeholder="组名，如 辣度" />
            <input
              v-model="g.valuesText"
              class="input"
              placeholder="可选值，用逗号分隔：微辣,中辣,重辣"
            />
            <button type="button" class="op is-danger" @click="form.flavors.splice(gi, 1)">删</button>
          </div>
          <p v-if="!form.flavors.length" class="hint is-quiet">不配口味 = 顾客直接加购，不用选规格。</p>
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
import {
  listDishes,
  createDish,
  updateDish,
  setDishStatus,
  deleteDish,
  listCategories,
  uploadImage
} from '../api/shopDish'

const emptyForm = () => ({
  id: null,
  name: '',
  categoryId: 0,
  price: '',
  image: '',
  description: '',
  status: 1,
  sort: 0,
  flavors: []
})

export default {
  name: 'DishManage',
  components: { AppShell },
  data () {
    return {
      dishes: [],
      categories: [],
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
      form: emptyForm()
    }
  },
  computed: {
    onSaleCount () {
      return this.dishes.filter(d => d.status === 1).length
    },
    offSaleCount () {
      return this.dishes.filter(d => d.status !== 1).length
    },
    filtered () {
      const kw = this.keyword.trim()
      return this.dishes.filter(d => {
        if (this.categoryId !== null && d.categoryId !== this.categoryId) return false
        if (this.statusFilter !== null && d.status !== this.statusFilter) return false
        if (kw && d.name.indexOf(kw) < 0) return false
        return true
      })
    }
  },
  created () {
    this.load()
    // 深链：#/dishes?new=1 直接开新增抽屉，方便从空菜单引导页跳过来
    if (this.$route.query.new === '1') {
      this.$nextTick(() => this.openCreate())
    }
  },
  methods: {
    money,

    async load () {
      this.loading = true
      try {
        const [dishes, categories] = await Promise.all([listDishes(), listCategories(1)])
        this.dishes = dishes || []
        this.categories = categories || []
      } catch (e) {
        // 请求层已经弹过提示，这里只保证不卡在骨架屏
      } finally {
        this.loading = false
      }
    },

    async toggleStatus (dish) {
      if (this.busyId) return
      this.busyId = dish.id
      const next = dish.status === 1 ? 0 : 1
      try {
        const updated = await setDishStatus(dish.id, next)
        dish.status = updated.status
        toastSuccess(next === 1 ? '已上架：' + dish.name : '已下架：' + dish.name)
      } catch (e) {
        // 失败保持原状态，不乐观更新
      } finally {
        this.busyId = null
      }
    },

    removeDish (dish) {
      const extra = dish.activeOrders > 0
        ? `（当前有 ${dish.activeOrders} 笔进行中订单，必须先处理完）`
        : ''
      if (!window.confirm(`删除「${dish.name}」？${extra}\n历史订单和评价不受影响。`)) return
      deleteDish(dish.id)
        .then(() => {
          this.dishes = this.dishes.filter(d => d.id !== dish.id)
          this.refreshCategoryCounts()
          toastSuccess('已删除：' + dish.name)
        })
        .catch(() => {})
    },

    refreshCategoryCounts () {
      listCategories(1).then(list => { this.categories = list || [] }).catch(() => {})
    },

    openCreate () {
      this.form = emptyForm()
      if (this.categoryId !== null) {
        this.form.categoryId = this.categoryId
      } else if (this.categories.length) {
        this.form.categoryId = this.categories[0].id
      }
      this.drawerOpen = true
    },

    openEdit (dish) {
      this.form = {
        id: dish.id,
        name: dish.name,
        categoryId: dish.categoryId,
        price: String(dish.price),
        image: dish.image || '',
        description: dish.description || '',
        status: dish.status,
        sort: dish.sort || 0,
        flavors: (dish.flavors || []).map(g => ({
          name: g.name,
          valuesText: g.values.join(',')
        }))
      }
      this.drawerOpen = true
    },

    closeDrawer () {
      if (this.saving) return
      this.drawerOpen = false
    },

    addFlavor () {
      this.form.flavors.push({ name: '', valuesText: '' })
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
        toastError('请填写菜品名称')
        return null
      }
      const price = Number(this.form.price)
      if (!(price > 0)) {
        toastError('价格必须大于 0')
        return null
      }
      if (!this.form.categoryId) {
        toastError('请选择分类')
        return null
      }
      const flavors = []
      for (const g of this.form.flavors) {
        const groupName = (g.name || '').trim()
        const values = (g.valuesText || '')
          .split(/[,，、]/)
          .map(v => v.trim())
          .filter(Boolean)
        if (!groupName) {
          toastError('口味组要有名字')
          return null
        }
        if (!values.length) {
          toastError('「' + groupName + '」还没有可选值')
          return null
        }
        flavors.push({ name: groupName, values })
      }
      return {
        name,
        categoryId: this.form.categoryId,
        price,
        image: this.form.image || null,
        description: this.form.description.trim() || null,
        status: this.form.status,
        sort: Number(this.form.sort) || 0,
        flavors
      }
    },

    async save () {
      const payload = this.buildPayload()
      if (!payload || this.saving) return
      this.saving = true
      try {
        if (this.form.id) {
          await updateDish(this.form.id, payload)
          toastSuccess('已保存')
        } else {
          await createDish(payload)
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
  height: 36px;
  padding: 0 10px;
  border-radius: var(--r-full);
  background: rgba(246, 241, 233, 0.08);
  box-shadow: inset 0 0 0 1px rgba(246, 241, 233, 0.12);
  color: rgba(246, 241, 233, 0.5);
  transition: box-shadow var(--dur-1) var(--ease-out-quart), background-color var(--dur-1) var(--ease-out-quart);
}

.search:focus-within {
  background: rgba(246, 241, 233, 0.13);
  box-shadow: inset 0 0 0 1px rgba(255, 143, 112, 0.55);
}

.search input {
  width: 132px;
  border: 0;
  background: transparent;
  color: #f6f1e9;
  font-size: 12.5px;
  outline: none;
}

.search input::placeholder {
  color: rgba(246, 241, 233, 0.36);
}

.search input::-webkit-search-cancel-button {
  display: none;
}

.search-clear {
  color: rgba(246, 241, 233, 0.5);
  font-size: 15px;
  line-height: 1;
  padding: 0 2px;
}

.btn-new {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 36px;
  padding: 0 16px;
  border-radius: var(--r-full);
  background: linear-gradient(180deg, #dc6248, var(--ember-500) 62%, var(--ember-600));
  color: #fff;
  font-size: 12.5px;
  font-weight: 650;
  box-shadow: var(--sh-ember);
  transition: transform var(--dur-1) var(--ease-out-quart), box-shadow var(--dur-1) var(--ease-out-quart);
}

.btn-new:hover {
  transform: translateY(-1px);
}

.btn-new:active {
  transform: translateY(0) scale(0.98);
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
  gap: 2px;
  padding: 3px;
  border-radius: var(--r-full);
  background: var(--surface-2);
  box-shadow: inset 0 0 0 1px var(--line-soft);
  overflow-x: auto;
  scrollbar-width: none;
  max-width: 100%;
}

.chips::-webkit-scrollbar {
  display: none;
}

.chip {
  flex: none;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 30px;
  padding: 0 13px;
  border-radius: var(--r-full);
  font-size: 12.5px;
  color: var(--ink-500);
  white-space: nowrap;
  transition: background-color var(--dur-1) var(--ease-out-quart), color var(--dur-1) var(--ease-out-quart);
}

.chip:hover {
  background: rgba(255, 255, 255, 0.7);
  color: var(--ink-800);
}

.chip.is-active {
  background: var(--card);
  color: var(--ink-900);
  font-weight: 650;
  box-shadow: 0 1px 2px rgba(20, 17, 14, 0.1), inset 0 0 0 1px rgba(20, 17, 14, 0.05);
}

.chip-count {
  font-size: 10.5px;
  color: var(--ink-400);
  font-variant-numeric: tabular-nums;
}

.chip.is-active .chip-count {
  color: var(--ember-700);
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
  padding: 0 12px;
  border-radius: var(--r-full);
  font-size: 12px;
  color: var(--ink-500);
  transition: background-color var(--dur-1) var(--ease-out-quart), color var(--dur-1) var(--ease-out-quart);
}

.seg.is-on {
  background: var(--card);
  color: var(--ink-900);
  font-weight: 650;
  box-shadow: 0 1px 2px rgba(20, 17, 14, 0.1);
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
  grid-template-columns: minmax(0, 2.6fr) 92px 84px minmax(0, 1.1fr) 64px 92px 96px;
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
  font-size: 13.5px;
  font-weight: 620;
  color: var(--ink-900);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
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
  color: var(--ink-600);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.cell-price {
  font-family: var(--font-serif);
  font-size: 15px;
  color: var(--ink-900);
  font-variant-numeric: tabular-nums;
}

.cell-price .cur {
  font-size: 11px;
  margin-right: 1px;
  color: var(--ink-400);
}

.cell-flavor {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
  min-width: 0;
}

.pill {
  padding: 1px 7px;
  border-radius: var(--r-full);
  background: var(--surface-2);
  box-shadow: inset 0 0 0 1px var(--line-soft);
  font-size: 10.5px;
  color: var(--ink-500);
  white-space: nowrap;
}

.muted {
  font-size: 12px;
  color: var(--ink-300);
}

.cell-sold {
  font-size: 12.5px;
  color: var(--ink-700);
  font-variant-numeric: tabular-nums;
}

.cell-sold .unit {
  margin-left: 2px;
  font-size: 10.5px;
  color: var(--ink-400);
}

.toggle {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  font-size: 11.5px;
  color: var(--ink-400);
  transition: color var(--dur-1) var(--ease-out-quart);
}

.toggle .track {
  position: relative;
  width: 32px;
  height: 18px;
  border-radius: var(--r-full);
  background: var(--line-strong);
  transition: background-color var(--dur-2) var(--ease-out-quart);
}

.toggle .knob {
  position: absolute;
  top: 2px;
  left: 2px;
  width: 14px;
  height: 14px;
  border-radius: var(--r-full);
  background: #fff;
  box-shadow: 0 1px 2px rgba(20, 17, 14, 0.25);
  transition: transform var(--dur-2) var(--ease-out-expo);
}

.toggle.is-on {
  color: var(--ok-700);
}

.toggle.is-on .track {
  background: var(--ok-600);
}

.toggle.is-on .knob {
  transform: translateX(14px);
}

.toggle:disabled {
  opacity: 0.55;
}

.toggle.is-block {
  height: 40px;
  padding: 0 12px;
  border-radius: var(--r-md);
  background: var(--surface-2);
  box-shadow: inset 0 0 0 1px var(--line-soft);
}

.cell-ops {
  display: flex;
  align-items: center;
  gap: 2px;
  justify-content: flex-end;
}

.op {
  height: 28px;
  padding: 0 9px;
  border-radius: var(--r-sm);
  font-size: 12px;
  color: var(--ink-600);
  transition: background-color var(--dur-1) var(--ease-out-quart), color var(--dur-1) var(--ease-out-quart);
}

.op:hover {
  background: var(--surface-2);
  color: var(--ink-900);
}

.op.is-danger:hover {
  background: rgba(200, 69, 43, 0.09);
  color: var(--ember-700);
}

/* 骨架 */
.skeleton-rows {
  padding: var(--space-2) 0;
}

.skeleton-row {
  height: 44px;
  margin: 12px var(--space-4);
  border-radius: var(--r-sm);
  background: linear-gradient(90deg, var(--surface-2) 25%, rgba(240, 232, 220, 0.4) 37%, var(--surface-2) 63%);
  background-size: 400% 100%;
  animation: shimmer 1.4s ease-in-out infinite;
}

@keyframes shimmer {
  from { background-position: 100% 0; }
  to { background-position: 0 0; }
}

.empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  padding: var(--space-7) var(--space-4);
  text-align: center;
}

.empty-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--ink-700);
}

.empty-sub {
  font-size: 12px;
  color: var(--ink-400);
}

.empty .btn-ghost {
  margin-top: var(--space-3);
}

.foot-note {
  margin-top: var(--space-4);
  font-size: 11.5px;
  color: var(--ink-400);
  text-align: center;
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
  width: min(520px, 100vw);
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

/* 口味编辑 */
.flavor-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.flavor-group {
  display: grid;
  grid-template-columns: 96px minmax(0, 1fr) 38px;
  gap: 6px;
  align-items: center;
  margin-bottom: 6px;
}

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
@media (max-width: 1040px) {
  .board-head {
    display: none;
  }

  /* 表格列在窄屏换行必然错位，改成三行卡片：名称 / 元信息 / 操作 */
  .row {
    display: grid;
    grid-template-columns: auto auto minmax(0, 1fr) auto auto;
    grid-template-areas:
      'name name name name name'
      'cat price flavor flavor sold'
      'status status status ops ops';
    align-items: center;
    gap: 8px 12px;
    padding: var(--space-4);
  }

  .cell-name { grid-area: name; }
  .cell-cat { grid-area: cat; }
  .cell-price { grid-area: price; }
  .cell-flavor { grid-area: flavor; }
  .cell-sold { grid-area: sold; justify-self: end; }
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

  .search input {
    width: 100%;
  }

  .search {
    flex: 1;
  }
}

@media (max-width: 640px) {
  .page {
    /* 底部 tabbar 是 fixed，不留白最后一行会被压住 */
    padding-bottom: 88px;
  }

  .form-row {
    grid-template-columns: minmax(0, 1fr);
  }

  .drawer {
    width: 100vw;
  }

  .toolbar {
    gap: var(--space-3);
  }

  .seg-group {
    display: none;
  }
}
</style>
