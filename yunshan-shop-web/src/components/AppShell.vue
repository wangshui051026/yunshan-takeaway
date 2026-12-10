<template>
  <div class="shell">
    <aside class="rail" aria-label="侧边导航">
      <div class="brand">
        <span class="mark" aria-hidden="true">云膳</span>
        <span class="brand-text">
          <strong>云膳小馆</strong>
          <small>商家工作台</small>
        </span>
      </div>

      <nav class="nav">
        <button
          v-for="item in nav"
          :key="item.key"
          class="nav-item"
          :class="{ 'is-active': isActive(item), 'is-locked': !item.ready }"
          :aria-current="isActive(item) ? 'page' : null"
          :title="item.ready ? item.label : item.label + ' · 即将开放'"
          @click="handleNav(item)"
        >
          <span class="ico" v-html="item.icon" aria-hidden="true"></span>
          <span class="label">{{ item.label }}</span>
          <span v-if="!item.ready" class="soon">soon</span>
        </button>
      </nav>

      <div class="rail-foot">
        <div class="who">
          <span class="avatar" aria-hidden="true">{{ initial }}</span>
          <span class="who-text">
            <strong>{{ shopName }}</strong>
            <small><i class="live"></i>营业中</small>
          </span>
        </div>
        <button class="icon-btn" title="退出登录" aria-label="退出登录" @click="logout">
          <svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="1.7"
               stroke-linecap="round" stroke-linejoin="round">
            <path d="M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4" />
            <path d="M16 17l5-5-5-5" />
            <path d="M21 12H9" />
          </svg>
        </button>
      </div>
    </aside>

    <main class="main">
      <slot />
    </main>

    <nav class="tabbar" aria-label="移动端导航">
      <button
        v-for="item in nav"
        :key="'tab-' + item.key"
        class="tab"
        :class="{ 'is-active': isActive(item) }"
        @click="handleNav(item)"
      >
        <span class="ico" v-html="item.icon" aria-hidden="true"></span>
        <span class="tab-label">{{ item.short || item.label }}</span>
      </button>
      <button class="tab" @click="logout">
        <span class="ico" v-html="icons.exit" aria-hidden="true"></span>
        <span class="tab-label">退出</span>
      </button>
    </nav>
  </div>
</template>

<script>
import { toastInfo } from '../utils/toast'
import { NAME_KEY, TOKEN_KEY } from '../api/request'

const ICONS = {
  orders: '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="M4 4h11l5 5v11a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1z"/><path d="M14 4v6h6"/><path d="M8 14h5"/><path d="M8 17.5h8"/></svg>',
  dish: '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="M4 4.5h7v15H4z"/><path d="M14.5 4.5H20v15h-5.5z"/><path d="M4 9.5h7M14.5 9.5H20"/></svg>',
  setmeal: '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="M3.5 8.5h17l-1.2 11a1 1 0 0 1-1 .9H5.7a1 1 0 0 1-1-.9z"/><path d="M8.5 8.5V6a3.5 3.5 0 0 1 7 0v2.5"/><path d="M9.5 13h5"/></svg>',
  chart: '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="M4 20V10"/><path d="M10 20V4"/><path d="M16 20v-7"/><path d="M22 20H2"/></svg>',
  gear: '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="3.2"/><path d="M19.4 15a1.6 1.6 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.6 1.6 0 0 0-1.8-.3 1.6 1.6 0 0 0-1 1.5V21a2 2 0 1 1-4 0v-.1a1.6 1.6 0 0 0-1-1.5 1.6 1.6 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.6 1.6 0 0 0 .3-1.8 1.6 1.6 0 0 0-1.5-1H3a2 2 0 1 1 0-4h.1a1.6 1.6 0 0 0 1.5-1 1.6 1.6 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.6 1.6 0 0 0 1.8.3H9a1.6 1.6 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.1a1.6 1.6 0 0 0 1 1.5 1.6 1.6 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.6 1.6 0 0 0-.3 1.8V9a1.6 1.6 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.1a1.6 1.6 0 0 0-1.5 1z"/></svg>',
  coupon: '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="M3 8.5V6a1 1 0 0 1 1-1h16a1 1 0 0 1 1 1v2.5a2.5 2.5 0 0 0 0 7V18a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1v-2.5a2.5 2.5 0 0 0 0-7z"/><path d="M12 7.5v9" stroke-dasharray="2 2"/></svg>',
  stock: '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="M3.5 7.5 12 3l8.5 4.5v9L12 21l-8.5-4.5z"/><path d="M3.5 7.5 12 12l8.5-4.5"/><path d="M12 12v9"/></svg>',
  rider: '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><circle cx="6" cy="17" r="2.6"/><circle cx="18" cy="17" r="2.6"/><path d="M8.6 17h6.8"/><path d="M9 7h4l3 7"/><circle cx="17" cy="5.5" r="1.8"/></svg>',
  money: '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><rect x="3" y="6" width="18" height="12" rx="2"/><circle cx="12" cy="12" r="2.6"/><path d="M6.5 9.5v5M17.5 9.5v5"/></svg>',
  exit: '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4"/><path d="M16 17l5-5-5-5"/><path d="M21 12H9"/></svg>'
}

export default {
  name: 'AppShell',
  data () {
    return {
      icons: ICONS,
      nav: [
        { key: 'orders', label: '订单处理', short: '订单', path: '/orders', icon: ICONS.orders, ready: true },
        { key: 'dish', label: '菜品管理', short: '菜品', path: '/dishes', icon: ICONS.dish, ready: true },
        { key: 'setmeal', label: '套餐管理', short: '套餐', path: '/setmeals', icon: ICONS.setmeal, ready: true },
        { key: 'stock', label: '库存沽清', short: '库存', path: '/stock', icon: ICONS.stock, ready: true },
        { key: 'coupon', label: '优惠券', short: '券', path: '/coupons', icon: ICONS.coupon, ready: true },
        { key: 'rider', label: '骑手配送', short: '配送', path: '/delivery', icon: ICONS.rider, ready: true },
        { key: 'chart', label: '经营统计', short: '统计', path: '/stats', icon: ICONS.chart, ready: true },
        { key: 'money', label: '财务报表', short: '财务', path: '/finance', icon: ICONS.money, ready: true },
        { key: 'gear', label: '店铺设置', short: '设置', icon: ICONS.gear, ready: false }
      ],
      shopName: localStorage.getItem(NAME_KEY) || '商家'
    }
  },
  computed: {
    initial () {
      return (this.shopName || '商').slice(0, 1)
    }
  },
  methods: {
    isActive (item) {
      return !!item.path && this.$route.path === item.path
    },
    handleNav (item) {
      if (!item.ready || !item.path) {
        toastInfo(item.label + ' 将在后续版本开放')
        return
      }
      if (this.$route.path !== item.path) {
        this.$router.push(item.path)
      }
    },
    logout () {
      localStorage.removeItem(TOKEN_KEY)
      localStorage.removeItem(NAME_KEY)
      this.$router.replace('/login')
    }
  }
}
</script>

<style scoped>
.shell {
  display: grid;
  grid-template-columns: var(--rail-w) minmax(0, 1fr);
  min-height: 100vh;
}
.rail {
  position: sticky;
  top: 0;
  height: 100vh;
  display: flex;
  flex-direction: column;
  gap: var(--space-5);
  padding: var(--space-5) var(--space-4) var(--space-4);
  background: var(--surface);
  border-right: 1px solid var(--line);
}

.brand {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 0 var(--space-1);
}

.mark {
  flex: none;
  width: 40px;
  height: 40px;
  display: grid;
  place-items: center;
  border-radius: 11px;
  background: var(--ink-900);
  color: #fdfbf8;
  font-family: var(--font-serif);
  font-size: 13px;
  letter-spacing: 1px;
}

.brand-text {
  display: flex;
  flex-direction: column;
  line-height: 1.25;
  overflow: hidden;
}

.brand-text strong {
  font-size: 14px;
  font-weight: 700;
  color: var(--ink-900);
  letter-spacing: 0.01em;
}

.brand-text small {
  font-size: 11px;
  color: var(--ink-400);
  letter-spacing: 0.06em;
}

.nav {
  display: flex;
  flex-direction: column;
  gap: 2px;
  flex: 1;
}

.nav-item {
  position: relative;
  display: flex;
  align-items: center;
  gap: 10px;
  height: 42px;
  padding: 0 12px;
  border-radius: var(--r-sm);
  color: var(--ink-500);
  font-size: 13.5px;
  font-weight: 500;
  text-align: left;
  transition: background-color var(--dur-1) var(--ease-out-quart), color var(--dur-1) var(--ease-out-quart);
}

.nav-item .ico {
  flex: none;
  display: grid;
  place-items: center;
  color: var(--ink-400);
  transition: color var(--dur-1) var(--ease-out-quart);
}

.nav-item:hover {
  background: var(--surface-2);
  color: var(--ink-800);
}

.nav-item.is-active {
  background: var(--ember-050);
  color: var(--ember-700);
  font-weight: 650;
}

.nav-item.is-active .ico {
  color: var(--ember-600);
}

.nav-item.is-active::before {
  content: '';
  position: absolute;
  left: -8px;
  top: 11px;
  bottom: 11px;
  width: 3px;
  border-radius: 0 3px 3px 0;
  background: var(--ember-500);
}

.nav-item.is-locked {
  color: var(--ink-400);
  cursor: default;
}

.nav-item.is-locked:hover {
  background: transparent;
  color: var(--ink-500);
}

.soon {
  margin-left: auto;
  font-size: 9.5px;
  letter-spacing: 0.08em;
  text-transform: uppercase;
  color: var(--ink-300);
  border: 1px solid var(--line);
  border-radius: var(--r-full);
  padding: 1px 6px;
}

.rail-foot {
  display: flex;
  align-items: center;
  gap: 8px;
  padding-top: var(--space-3);
  border-top: 1px solid var(--line-soft);
}

.who {
  display: flex;
  align-items: center;
  gap: 9px;
  min-width: 0;
  flex: 1;
}

.avatar {
  flex: none;
  width: 32px;
  height: 32px;
  border-radius: var(--r-full);
  display: grid;
  place-items: center;
  background: var(--surface-2);
  box-shadow: inset 0 0 0 1px var(--line);
  color: var(--ink-700);
  font-size: 13px;
  font-weight: 600;
}

.who-text {
  display: flex;
  flex-direction: column;
  line-height: 1.3;
  min-width: 0;
}

.who-text strong {
  font-size: 12.5px;
  color: var(--ink-800);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.who-text small {
  display: flex;
  align-items: center;
  gap: 5px;
  font-size: 11px;
  color: var(--ink-400);
}

.live {
  width: 6px;
  height: 6px;
  border-radius: var(--r-full);
  background: var(--ok-600);
  box-shadow: 0 0 0 3px rgba(30, 122, 90, 0.14);
}

.icon-btn {
  flex: none;
  width: 32px;
  height: 32px;
  border-radius: var(--r-sm);
  display: grid;
  place-items: center;
  color: var(--ink-400);
  transition: background-color var(--dur-1) var(--ease-out-quart), color var(--dur-1) var(--ease-out-quart);
}

.icon-btn:hover {
  background: var(--danger-050);
  color: var(--danger-600);
}

/* ---------------- 主区 ---------------- */
.main {
  min-width: 0;
  padding: var(--space-5) var(--space-6) var(--space-7);
}

.tabbar {
  display: none;
}

/* ---------------- 响应式 ---------------- */
@media (max-width: 1180px) {
  .shell {
    grid-template-columns: var(--rail-w-collapsed) minmax(0, 1fr);
  }

  .brand-text,
  .label,
  .soon,
  .who-text {
    display: none;
  }

  .rail {
    align-items: center;
    padding-left: var(--space-2);
    padding-right: var(--space-2);
  }

  .nav-item {
    justify-content: center;
    padding: 0;
    width: 44px;
  }

  .nav-item.is-active::before {
    display: none;
  }

  .rail-foot {
    flex-direction: column;
  }

  .who {
    justify-content: center;
  }
}

@media (max-width: 640px) {
  .shell {
    grid-template-columns: minmax(0, 1fr);
  }

  .rail {
    display: none;
  }

  .main {
    padding: var(--space-4) var(--space-4) 88px;
  }

  .tabbar {
    position: fixed;
    left: 0;
    right: 0;
    bottom: 0;
    z-index: var(--z-sticky);
    display: flex;
    align-items: stretch;
    justify-content: space-around;
    gap: 2px;
    padding: 6px 6px calc(6px + env(safe-area-inset-bottom));
    background: rgba(255, 255, 255, 0.96);
    border-top: 1px solid var(--line);
  }

  .tab {
    flex: 1;
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    gap: 3px;
    height: 52px;
    border-radius: var(--r-sm);
    color: var(--ink-400);
    font-size: 11px;
    transition: color var(--dur-1) var(--ease-out-quart), background-color var(--dur-1) var(--ease-out-quart);
  }

  .tab.is-active {
    color: var(--ember-600);
    background: var(--ember-050);
  }

  .tab-label {
    letter-spacing: 0.02em;
  }
}
/* ============================================================
   v2 深色侧栏：和控制带同源，整页读起来是一个整体
   （只覆盖颜色，不动布局，所以放在媒体查询之后也安全）
   ============================================================ */
.rail {
  background:
    radial-gradient(120% 60% at 50% 0%, #241d17 0%, transparent 62%),
    linear-gradient(180deg, #1b1611 0%, var(--ink-900) 62%, #100d0a 100%);
  border-right: 0;
  color: #f4efe8;
  overflow: hidden;
  isolation: isolate;
}

/* 底部一层微光，像台灯打在台面上 */
.rail::after {
  content: '';
  position: absolute;
  left: -28%;
  bottom: -20%;
  width: 150%;
  aspect-ratio: 1;
  background: radial-gradient(circle at 50% 50%, rgba(200, 69, 43, 0.2), transparent 62%);
  filter: blur(30px);
  z-index: -1;
  pointer-events: none;
}

.mark {
  background: rgba(244, 239, 232, 0.1);
  color: #fdfbf8;
  box-shadow: inset 0 0 0 1px rgba(244, 239, 232, 0.14);
}

.brand-text strong {
  color: #f6f1e9;
}

.brand-text small {
  color: rgba(244, 239, 232, 0.38);
}

.nav-item {
  color: rgba(244, 239, 232, 0.6);
}

.nav-item .ico {
  color: rgba(244, 239, 232, 0.4);
}

.nav-item:hover {
  background: rgba(244, 239, 232, 0.07);
  color: #f6f1e9;
}

.nav-item:hover .ico {
  color: rgba(244, 239, 232, 0.82);
}

.nav-item.is-active {
  background: linear-gradient(90deg, rgba(244, 239, 232, 0.14), rgba(244, 239, 232, 0.04));
  color: #ffffff;
}

.nav-item.is-active .ico {
  color: #ff9d82;
}

.nav-item.is-active::before {
  background: #ff8f70;
  box-shadow: 0 0 12px rgba(255, 143, 112, 0.65);
}

.nav-item.is-locked {
  color: rgba(244, 239, 232, 0.3);
}

.nav-item.is-locked:hover {
  background: transparent;
  color: rgba(244, 239, 232, 0.44);
}

.soon {
  color: rgba(244, 239, 232, 0.34);
  border-color: rgba(244, 239, 232, 0.14);
}

.rail-foot {
  border-top-color: rgba(244, 239, 232, 0.1);
}

.avatar {
  background: rgba(244, 239, 232, 0.12);
  color: #f6f1e9;
  box-shadow: inset 0 0 0 1px rgba(244, 239, 232, 0.16);
}

.who-text strong {
  color: #f6f1e9;
}

.who-text small {
  color: rgba(244, 239, 232, 0.42);
}

.live {
  background: #4ade80;
  box-shadow: 0 0 0 3px rgba(74, 222, 128, 0.16);
}

.icon-btn {
  color: rgba(244, 239, 232, 0.5);
}

.icon-btn:hover {
  background: rgba(229, 72, 77, 0.2);
  color: #ffb4a8;
}
</style>