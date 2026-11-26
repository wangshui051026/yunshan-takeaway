import Vue from 'vue'
import VueRouter from 'vue-router'
import Login from '../views/Login.vue'
import Overview from '../views/Overview.vue'

Vue.use(VueRouter)

const routes = [
  { path: '/', redirect: '/overview' },
  { path: '/login', name: 'login', component: Login },
  { path: '/overview', name: 'overview', component: Overview, meta: { requiresAuth: true } },
  // W4 补：/orders（全量订单监控）、/dishes、/accounts、/logs —— 先由 AppShell 标「待 W4」
  { path: '*', redirect: '/overview' }
]

const router = new VueRouter({
  mode: 'hash',
  routes
})

router.beforeEach((to, from, next) => {
  const token = localStorage.getItem('yunshan_admin_token')
  if (to.meta && to.meta.requiresAuth && !token) {
    next({ path: '/login' })
    return
  }
  if (to.path === '/login' && token) {
    next({ path: '/overview' })
    return
  }
  next()
})

export default router
