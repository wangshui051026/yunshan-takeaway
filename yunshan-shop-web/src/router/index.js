import Vue from 'vue'
import VueRouter from 'vue-router'
import Login from '../views/Login.vue'
import OrderList from '../views/OrderList.vue'

Vue.use(VueRouter)

const routes = [
  { path: '/', redirect: '/orders' },
  { path: '/login', name: 'login', component: Login },
  { path: '/orders', name: 'orders', component: OrderList, meta: { requiresAuth: true } }
]

const router = new VueRouter({
  mode: 'hash',
  routes
})

// 未登录一律回登录页，避免页面打开就报 401
router.beforeEach((to, from, next) => {
  const token = localStorage.getItem('yunshan_shop_token')
  if (to.meta && to.meta.requiresAuth && !token) {
    next({ path: '/login' })
    return
  }
  if (to.path === '/login' && token) {
    next({ path: '/orders' })
    return
  }
  next()
})

export default router
