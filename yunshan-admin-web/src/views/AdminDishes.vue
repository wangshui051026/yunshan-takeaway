<template>
  <AppShell active="dishes">
    <div class="page">
      <header class="hero">
        <span class="aura" aria-hidden="true"></span>

        <div class="hero-lead">
          <p class="eyebrow">菜品审核</p>
          <div class="hero-num-row">
            <span class="hero-num">{{ dishes.length }}</span>
            <div class="hero-num-side">
              <span class="hero-unit">道菜</span>
              <span class="hero-sub">
                在售 {{ onSale }}<span class="dot">·</span>停售 {{ dishes.length - onSale }}<span class="dot">·</span>只读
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
            <input v-model="keyword" type="search" placeholder="搜菜品名" />
          </label>
        </div>
      </header>

      <div class="toolbar">
        <div class="chips" role="tablist" aria-label="按分类筛选">
          <button type="button" class="chip" :class="{ 'is-active': categoryId === null }" @click="categoryId = null">
            全部<span class="chip-count">{{ dishes.length }}</span>
          </button>
          <button
            v-for="c in categories"
            :key="c.id"
            type="button"
            class="chip"
            :class="{ 'is-active': categoryId === c.id }"
            @click="categoryId = c.id"
          >{{ c.name }}<span class="chip-count">{{ c.dishCount }}</span></button>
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

      <section class="board" aria-label="菜品列表">
        <div class="board-head">
          <span class="col-name">菜品</span>
          <span class="col-cat">分类</span>
          <span class="col-price">价格</span>
          <span class="col-flavor">规格</span>
          <span class="col-sold">销量</span>
          <span class="col-status">状态</span>
        </div>

        <div v-if="loading" class="skeleton-rows">
          <div v-for="i in 6" :key="i" class="skeleton-row"></div>
        </div>

        <article v-for="(d, i) in filtered" v-else :key="d.id" class="row" :class="{ 'is-off': d.status !== 1 }"
                 :style="{ '--i': i }">
          <div class="cell-name">
            <span class="thumb">
              <img v-if="d.image" :src="d.image" :alt="d.name" loading="lazy" />
              <span v-else class="thumb-fallback">{{ d.name.slice(0, 1) }}</span>
            </span>
            <span class="name-text">
              <strong>{{ d.name }}</strong>
              <small>{{ d.description || '暂无描述' }}</small>
            </span>
          </div>
          <div class="cell-cat">{{ d.categoryName || '未分类' }}</div>
          <div class="cell-price"><i>¥</i>{{ money(d.price) }}</div>
          <div class="cell-flavor">
            <template v-if="d.flavors.length">
              <span v-for="g in d.flavors" :key="g.name" class="pill">{{ g.name }}</span>
            </template>
            <span v-else class="muted">—</span>
          </div>
          <div class="cell-sold">{{ d.soldCount }}<span class="unit">份</span></div>
          <div class="cell-status">
            <span class="st" :class="d.status === 1 ? 'is-on' : 'is-off'">
              {{ d.status === 1 ? '在售' : '停售' }}
            </span>
            <span v-if="d.activeOrders > 0" class="busy" :title="d.activeOrders + ' 笔进行中订单'">
              {{ d.activeOrders }} 在途
            </span>
          </div>
        </article>

        <div v-if="!loading && !filtered.length" class="empty">
          <p class="empty-title">没有符合条件的菜品</p>
        </div>
      </section>

      <!-- ============ 套餐审核（只读，W5） ============ -->
      <section class="board board-setmeal" aria-label="套餐列表">
        <header class="board-title">
          <h2>套餐</h2>
          <span class="board-sub">
            {{ setmeals.length }} 个 · 只读 · 审核重点是「套餐价是否真的比单点便宜」
          </span>
        </header>

        <div class="board-head is-setmeal">
          <span class="col-name">套餐</span>
          <span class="col-cat">分类</span>
          <span class="col-price">套餐价</span>
          <span class="col-flavor">优惠额</span>
          <span class="col-sold">含菜品</span>
          <span class="col-status">状态</span>
        </div>

        <div v-if="loading" class="skeleton-rows">
          <div v-for="i in 3" :key="'s' + i" class="skeleton-row"></div>
        </div>

        <article v-for="(s, i) in setmeals" v-else :key="'sm-' + s.id" class="row"
                 :class="{ 'is-off': s.status !== 1 }" :style="{ '--i': i }">
          <div class="cell-name">
            <span class="thumb">
              <img v-if="s.image" :src="s.image" :alt="s.name" loading="lazy" />
              <span v-else class="thumb-fallback">{{ s.name.slice(0, 1) }}</span>
            </span>
            <span class="name-text">
              <strong>{{ s.name }}</strong>
              <small>{{ s.description || '暂无描述' }}</small>
            </span>
          </div>
          <div class="cell-cat">{{ s.categoryName || '未分类' }}</div>
          <div class="cell-price">
            <i>¥</i>{{ money(s.price) }}
            <em class="was">¥{{ money(s.originalPrice) }}</em>
          </div>
          <div class="cell-flavor">
            <span v-if="s.discount > 0" class="pill is-ok">省 ¥{{ money(s.discount) }}</span>
            <span v-else-if="s.discount === 0" class="muted">不省</span>
            <!-- 负优惠额是审核最该发现的问题：套餐比单点还贵，顾客一算就走 -->
            <span v-else class="pill is-bad">贵 ¥{{ money(-s.discount) }}</span>
          </div>
          <div class="cell-sold">{{ s.dishKinds }}<span class="unit">道</span></div>
          <div class="cell-status">
            <span class="st" :class="s.status === 1 ? 'is-on' : 'is-off'">
              {{ s.status === 1 ? '在售' : '停售' }}
            </span>
            <span v-if="s.activeOrders > 0" class="busy" :title="s.activeOrders + ' 笔进行中订单'">
              {{ s.activeOrders }} 在途
            </span>
          </div>
        </article>

        <div v-if="!loading && !setmeals.length" class="empty">
          <p class="empty-title">还没有套餐</p>
        </div>
      </section>

      <p class="foot-note">
        后台只读——菜品与套餐的改价与上下架都归商家端独占，后台能改的话商家会怀疑自己的菜单为什么自己变了。
      </p>
    </div>
  </AppShell>
</template>

<script>
import AppShell from '../components/AppShell.vue'
import { money } from '../utils/format'
import {
  listAllDishes,
  allCategories,
  listAllSetmeals,
  allSetmealCategories
} from '../api/admin'

export default {
  name: 'AdminDishes',
  components: { AppShell },
  data () {
    return {
      dishes: [],
      categories: [],
      setmeals: [],
      setmealCategories: [],
      keyword: '',
      categoryId: null,
      statusFilter: null,
      statusOptions: [
        { label: '不限', value: null },
        { label: '在售', value: 1 },
        { label: '停售', value: 0 }
      ],
      loading: true
    }
  },
  computed: {
    onSale () {
      return this.dishes.filter(d => d.status === 1).length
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
  },
  methods: {
    money,
    async load () {
      this.loading = true
      try {
        const [dishes, categories, setmeals, setmealCategories] = await Promise.all([
          listAllDishes(),
          allCategories(),
          listAllSetmeals(),
          allSetmealCategories()
        ])
        this.dishes = dishes || []
        this.categories = categories || []
        this.setmeals = setmeals || []
        this.setmealCategories = setmealCategories || []
      } catch (e) {
        // 请求层已提示
      } finally {
        this.loading = false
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
  right: -18%;
  top: -48%;
  width: 52%;
  aspect-ratio: 1;
  border-radius: 50%;
  background: radial-gradient(circle at 50% 50%, rgba(200, 69, 43, 0.32), transparent 66%);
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
  width: 150px;
  border: 0;
  background: transparent;
  color: #f6f1e9;
  font-size: 12.5px;
  outline: none;
}

.search input::placeholder {
  color: rgba(246, 241, 233, 0.36);
}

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
}

.seg.is-on {
  background: var(--card);
  color: var(--ink-900);
  font-weight: 650;
  box-shadow: 0 1px 2px rgba(20, 17, 14, 0.1);
}

.board {
  margin-top: var(--space-4);
  background: var(--card);
  border-radius: var(--r-lg);
  box-shadow: var(--sh-sm), inset 0 0 0 1px var(--line-soft);
  overflow: hidden;
}

/* 套餐板块：单独一块，标题写在板子内部，明确「这是另一类东西」 */
.board-setmeal {
  margin-top: var(--space-5);
}

.board-title {
  display: flex;
  align-items: baseline;
  gap: var(--space-3);
  padding: var(--space-4) var(--space-4) var(--space-2);
}

.board-title h2 {
  font-size: 14px;
  font-weight: 650;
  color: var(--ink-900);
}

.board-sub {
  font-size: 11.5px;
  color: var(--ink-400);
}

/* 优惠额与「贵了」的视觉区分：绿=省钱，红=标错价（审核重点） */
.pill.is-ok {
  background: var(--ok-050, #e8f4ef);
  color: var(--ok-700, #1e7a5a);
  font-variant-numeric: tabular-nums;
}

.pill.is-bad {
  background: var(--danger-050, #fdecea);
  color: var(--danger-600, #c0392b);
  font-variant-numeric: tabular-nums;
}

/* 划线原价：不抢套餐价的权重 */
.cell-price .was {
  margin-left: 5px;
  font-size: 10.5px;
  font-style: normal;
  font-weight: 400;
  color: var(--ink-300);
  text-decoration: line-through;
}

.board-head,
.row {
  display: grid;
  grid-template-columns: minmax(0, 2.4fr) 104px 88px minmax(0, 1fr) 68px 132px;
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
  min-height: 64px;
  border-bottom: 1px solid var(--line-soft);
  animation: row-in var(--duration-slow) var(--ease-smooth-out) both;
  animation-delay: calc(var(--i) * 22ms);
}

.row:last-child {
  border-bottom: 0;
}

.row.is-off .name-text strong,
.row.is-off .cell-price {
  color: var(--ink-400);
}

.row.is-off .thumb {
  filter: grayscale(0.85);
  opacity: 0.72;
}

@keyframes row-in {
  from { opacity: 0; transform: translateY(4px); }
  to { opacity: 1; transform: translateY(0); }
}

.cell-name {
  display: flex;
  align-items: center;
  gap: 11px;
  min-width: 0;
}

.thumb {
  flex: none;
  width: 42px;
  height: 42px;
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
  font-size: 16px;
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

.cell-price i {
  font-style: normal;
  font-size: 11px;
  color: var(--ink-400);
  margin-right: 1px;
}

.cell-flavor {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}

.pill {
  padding: 1px 7px;
  border-radius: var(--r-full);
  background: var(--surface-2);
  box-shadow: inset 0 0 0 1px var(--line-soft);
  font-size: 10.5px;
  color: var(--ink-500);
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

.cell-status {
  display: flex;
  align-items: center;
  gap: 6px;
}

.st {
  display: inline-block;
  padding: 2px 9px;
  border-radius: var(--r-full);
  font-size: 11px;
}

.st.is-on {
  background: rgba(30, 122, 90, 0.12);
  color: var(--ok-700);
}

.st.is-off {
  background: var(--surface-2);
  color: var(--ink-400);
}

.busy {
  font-size: 10px;
  padding: 1px 7px;
  border-radius: var(--r-full);
  background: rgba(245, 197, 107, 0.18);
  color: #8a5c14;
}

.empty {
  padding: var(--space-7) var(--space-4);
  text-align: center;
  font-size: 13px;
  color: var(--ink-400);
}

.skeleton-rows {
  padding: var(--space-2) 0;
}

.skeleton-row {
  height: 42px;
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

  .row {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 8px 14px;
    padding: var(--space-4);
  }

  .cell-name {
    flex: 1 1 100%;
  }

  .cell-status {
    margin-left: auto;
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

  .seg-group {
    display: none;
  }
}
</style>
