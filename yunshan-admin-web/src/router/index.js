import Vue from 'vue'
import VueRouter from 'vue-router'
import Login from '../views/Login.vue'
import Overview from '../views/Overview.vue'
import AdminOrders from '../views/AdminOrders.vue'
import AdminDishes from '../views/AdminDishes.vue'
import Accounts from '../views/Accounts.vue'
import Logs from '../views/Logs.vue'
import AdminMonitor from '../views/AdminMonitor.vue'
import AdminMembers from '../views/AdminMembers.vue'

Vue.use(VueRouter)

const routes = [
  { path: '/', redirect: '/overview' },
  { path: '/login', name: 'login', component: Login },
  { path: '/overview', name: 'overview', component: Overview, meta: { requiresAuth: true } },
  { path: '/orders', name: 'orders', component: AdminOrders, meta: { requiresAuth: true } },
  { path: '/dishes', name: 'dishes', component: AdminDishes, meta: { requiresAuth: true } },
  { path: '/accounts', name: 'accounts', component: Accounts, meta: { requiresAuth: true, superOnly: true } },
  { path: '/monitor', name: 'monitor', component: AdminMonitor, meta: { requiresAuth: true } },
  { path: '/members', name: 'members', component: AdminMembers, meta: { requiresAuth: true } },
  { path: '/logs', name: 'logs', component: Logs, meta: { requiresAuth: true } },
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
  // 账号管理只有超级管理员能进：前端挡一层，后端还有一层
  if (to.meta && to.meta.superOnly && localStorage.getItem('yunshan_admin_role') !== '1') {
    next({ path: '/overview' })
    return
  }
  next()
})

export default router
