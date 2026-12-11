<template>
  <div class="shell">
    <!-- 左侧导航：品牌 + 一级菜单 + 身份 -->
    <aside class="rail" :class="{ 'is-compact': compact }">
      <div class="brand">
        <span class="brand-mark serif">云膳</span>
        <span class="brand-sub">运营控制台</span>
      </div>

      <nav class="nav" aria-label="主导航">
        <button
          v-for="item in visibleItems"
          :key="item.key"
          class="nav-item"
          :class="{ 'is-active': isActive(item), 'is-todo': item.todo }"
          :disabled="item.todo"
          :title="item.todo ? item.label + '（W4 开放）' : item.label"
          @click="go(item)"
        >
          <span class="nav-icon" v-html="item.icon" aria-hidden="true"></span>
          <span class="nav-label">{{ item.label }}</span>
          <span v-if="item.todo" class="nav-tag">W4</span>
        </button>
      </nav>

      <div class="rail-foot">
        <div class="who">
          <span class="avatar" aria-hidden="true">{{ initial }}</span>
          <span class="who-text">
            <span class="who-name">{{ name }}</span>
            <span class="who-role">{{ roleText }}</span>
          </span>
        </div>
        <button class="logout" type="button" @click="logout">退出</button>
      </div>
    </aside>

    <!-- 内容区 -->
    <main class="main">
      <slot></slot>
    </main>
  </div>
</template>

<script>
import { TOKEN_KEY, NAME_KEY, ROLE_KEY } from '../api/request'
import { toastInfo } from '../utils/toast'

const ICONS = {
  overview: '<svg viewBox="0 0 20 20" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.5"><rect x="2.5" y="2.5" width="6" height="6" rx="1.4"/><rect x="11.5" y="2.5" width="6" height="6" rx="1.4"/><rect x="2.5" y="11.5" width="6" height="6" rx="1.4"/><rect x="11.5" y="11.5" width="6" height="6" rx="1.4"/></svg>',
  orders: '<svg viewBox="0 0 20 20" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.5"><path d="M4.5 3.5h11v13l-2.2-1.4-2.3 1.4-2.3-1.4-2.2 1.4z" stroke-linejoin="round"/><path d="M7.4 7h5.2M7.4 10.2h5.2" stroke-linecap="round"/></svg>',
  dishes: '<svg viewBox="0 0 20 20" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.5"><circle cx="10" cy="10" r="7"/><circle cx="10" cy="10" r="3.2"/></svg>',
  accounts: '<svg viewBox="0 0 20 20" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.5"><circle cx="8" cy="7" r="2.8"/><path d="M2.8 16.2c0-2.6 2.3-4.2 5.2-4.2s5.2 1.6 5.2 4.2" stroke-linecap="round"/><path d="M14.2 6.2a2.4 2.4 0 0 1 0 4.6M15.4 16.2c0-1.6-.5-2.7-1.4-3.5" stroke-linecap="round"/></svg>',
  logs: '<svg viewBox="0 0 20 20" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.5"><rect x="3.5" y="2.8" width="13" height="14.4" rx="1.6"/><path d="M6.8 6.6h6.4M6.8 9.8h6.4M6.8 13h4" stroke-linecap="round"/></svg>',
  // 监控：折线 + 脉搏，表达「实时状态」
  monitor: '<svg viewBox="0 0 20 20" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.5"><rect x="2.5" y="3.5" width="15" height="13" rx="2"/><path d="M5 12.5l2.4-3.2 2 2.2 1.8-3 1.6 2.2 1.7-1.6" stroke-linecap="round" stroke-linejoin="round"/></svg>',
  // 会员：人头 + 星，表达「分级」
  members: '<svg viewBox="0 0 20 20" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.5"><circle cx="8.4" cy="7.2" r="2.8"/><path d="M3.2 16.4c0-2.7 2.3-4.4 5.2-4.4s5.2 1.7 5.2 4.4" stroke-linecap="round"/><path d="M15.1 6.1l.7 1.5 1.6.2-1.2 1.1.3 1.6-1.4-.8-1.4.8.3-1.6-1.2-1.1 1.6-.2z" stroke-linejoin="round"/></svg>'
}

export default {
  name: 'AppShell',
  props: {
    active: { type: String, default: 'overview' }
  },
  data () {
    return {
      compact: false,
      name: localStorage.getItem(NAME_KEY) || '管理员',
      role: localStorage.getItem(ROLE_KEY) || '',
      items: [
        { key: 'overview', label: '总览', icon: ICONS.overview, to: '/overview' },
        { key: 'monitor', label: '运营监控', icon: ICONS.monitor, to: '/monitor' },
        { key: 'orders', label: '订单监控', icon: ICONS.orders, to: '/orders' },
        { key: 'dishes', label: '菜品审核', icon: ICONS.dishes, to: '/dishes' },
        { key: 'members', label: '会员积分', icon: ICONS.members, to: '/members' },
        { key: 'accounts', label: '账号权限', icon: ICONS.accounts, to: '/accounts', superOnly: true },
        { key: 'logs', label: '操作日志', icon: ICONS.logs, to: '/logs' }
      ]
    }
  },
  computed: {
    visibleItems () {
      // 运营看不到「账号权限」：不是藏起来防谁，是别让点进去吃 403
      const isSuper = this.role === '1'
      return this.items.filter(item => !item.superOnly || isSuper)
    },
    initial () {
      return (this.name || '管').trim().charAt(0)
    },
    roleText () {
      if (this.role === '1') return '超级管理员'
      if (this.role === '2') return '运营'
      return '后台账号'
    }
  },
  mounted () {
    this.syncCompact()
    window.addEventListener('resize', this.syncCompact)
  },
  beforeDestroy () {
    window.removeEventListener('resize', this.syncCompact)
  },
  methods: {
    syncCompact () {
      this.compact = window.innerWidth <= 1180 && window.innerWidth > 860
    },
    isActive (item) {
      if (item.to) {
        return this.$route.path === item.to
      }
      return item.key === this.active
    },
    go (item) {
      if (item.todo) {
        toastInfo(item.label + ' 将在 W4 开放')
        return
      }
      if (item.to && this.$route.path !== item.to) {
        this.$router.push(item.to)
      }
    },
    logout () {
      localStorage.removeItem(TOKEN_KEY)
      localStorage.removeItem(NAME_KEY)
      localStorage.removeItem(ROLE_KEY)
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

/* ---------------- 侧栏 ---------------- */
.rail {
  position: sticky;
  top: 0;
  height: 100vh;
  display: flex;
  flex-direction: column;
  gap: var(--space-5);
  padding: var(--space-5) var(--space-4) var(--space-4);
  background:
    radial-gradient(120% 60% at 50% 0%, #241d17 0%, transparent 62%),
    linear-gradient(180deg, #1b1611 0%, var(--ink-900) 62%, #100d0a 100%);
  color: #f4efe8;
  overflow: hidden;
  isolation: isolate;
}

/* 底部一层微光，和商家端同一手法 */
.rail::after {
  content: '';
  position: absolute;
  left: -28%;
  bottom: -20%;
  width: 150%;
  aspect-ratio: 1;
  background: radial-gradient(circle at 50% 50%, rgba(200, 69, 43, 0.18), transparent 62%);
  filter: blur(30px);
  z-index: -1;
  pointer-events: none;
}

.brand {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: 0 var(--space-2);
}

.brand-mark {
  font-size: 19px;
  letter-spacing: 0.16em;
}

.brand-sub {
  font-size: 10px;
  letter-spacing: 0.28em;
  color: rgba(244, 239, 232, 0.42);
}

.nav {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.nav-item {
  position: relative;
  display: flex;
  align-items: center;
  gap: 10px;
  height: 40px;
  padding: 0 var(--space-2);
  border-radius: var(--r-md);
  color: rgba(244, 239, 232, 0.66);
  transition: background-color var(--dur-1) var(--ease-out-quart), color var(--dur-1) var(--ease-out-quart);
}

.nav-item:hover:not(.is-todo) {
  background: rgba(244, 239, 232, 0.07);
  color: #f4efe8;
}

.nav-item.is-active {
  background: linear-gradient(90deg, rgba(244, 239, 232, 0.14), rgba(244, 239, 232, 0.04));
  color: #fff;
}

/* 激活态用朱橙脊线，和商家端同一套语言 */
.nav-item.is-active::before {
  content: '';
  position: absolute;
  left: -8px;
  top: 11px;
  bottom: 11px;
  width: 3px;
  border-radius: 0 3px 3px 0;
  background: #ff8f70;
  box-shadow: 0 0 12px rgba(255, 143, 112, 0.65);
}

.nav-item.is-todo {
  cursor: not-allowed;
  color: rgba(244, 239, 232, 0.3);
}

.nav-icon {
  display: inline-flex;
  flex: none;
}

.nav-label {
  font-size: 13px;
  font-weight: 500;
  white-space: nowrap;
}

.nav-tag {
  margin-left: auto;
  font-size: 9.5px;
  letter-spacing: 0.08em;
  padding: 1px 5px;
  border-radius: var(--r-sm);
  color: rgba(244, 239, 232, 0.45);
  box-shadow: inset 0 0 0 1px rgba(244, 239, 232, 0.14);
}

.rail-foot {
  margin-top: auto;
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  padding-top: var(--space-4);
  border-top: 1px solid rgba(244, 239, 232, 0.1);
}

.who {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
  padding: 0 var(--space-1);
}

.avatar {
  flex: none;
  display: grid;
  place-items: center;
  width: 30px;
  height: 30px;
  border-radius: var(--r-full);
  background: rgba(244, 239, 232, 0.12);
  font-size: 12.5px;
  color: #f4efe8;
}

.who-text {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.who-name {
  font-size: 12.5px;
  color: rgba(244, 239, 232, 0.92);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.who-role {
  font-size: 10.5px;
  color: rgba(244, 239, 232, 0.4);
}

.logout {
  height: 32px;
  border-radius: var(--r-md);
  font-size: 12px;
  color: rgba(244, 239, 232, 0.6);
  box-shadow: inset 0 0 0 1px rgba(244, 239, 232, 0.14);
  transition: background-color var(--dur-1) var(--ease-out-quart), color var(--dur-1) var(--ease-out-quart);
}

.logout:hover {
  background: rgba(244, 239, 232, 0.08);
  color: #f4efe8;
}

/* ---------------- 内容 ---------------- */
.main {
  min-width: 0;
}

/* ---------------- 折叠（1180 及以下） ---------------- */
.rail.is-compact {
  padding-left: var(--space-2);
  padding-right: var(--space-2);
  align-items: center;
}

.rail.is-compact .brand-sub,
.rail.is-compact .nav-label,
.rail.is-compact .nav-tag,
.rail.is-compact .who-text {
  display: none;
}

.rail.is-compact .nav-item {
  justify-content: center;
  width: 44px;
  padding: 0;
}

.rail.is-compact .nav-item.is-active::before {
  left: -6px;
}

.rail.is-compact .rail-foot {
  width: 100%;
  align-items: center;
}

.rail.is-compact .logout {
  width: 44px;
}

/* ---------------- 窄屏：侧栏转顶部横条（860 及以下） ---------------- */
@media (max-width: 860px) {
  .shell {
    grid-template-columns: minmax(0, 1fr);
  }

  .rail {
    position: static;
    height: auto;
    flex-direction: row;
    align-items: center;
    gap: var(--space-3);
    padding: var(--space-3) var(--space-4);
    overflow-x: auto;
  }

  .brand {
    padding: 0;
  }

  .brand-sub {
    display: none;
  }

  .nav {
    flex-direction: row;
    gap: var(--space-1);
  }

  .nav-item {
    height: 34px;
    padding: 0 10px;
  }

  .nav-item.is-active::before {
    left: 10px;
    right: 10px;
    top: auto;
    bottom: -3px;
    width: auto;
    height: 2px;
    border-radius: 2px 2px 0 0;
  }

  .nav-tag {
    display: none;
  }

  .rail-foot {
    margin-top: 0;
    margin-left: auto;
    flex-direction: row;
    align-items: center;
    border-top: 0;
    padding-top: 0;
  }

  .who-name {
    max-width: 72px;
  }

  .who-role {
    display: none;
  }

  .logout {
    width: auto;
    padding: 0 10px;
  }
}

@media (max-width: 560px) {
  .who {
    display: none;
  }

  .nav-label {
    display: none;
  }

  .nav-item {
    width: 38px;
    padding: 0;
    justify-content: center;
  }

  .nav-item.is-active::before {
    left: 6px;
    right: 6px;
  }
}
</style>
