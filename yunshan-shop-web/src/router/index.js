import Vue from 'vue'
import VueRouter from 'vue-router'
import Login from '../views/Login.vue'
import OrderList from '../views/OrderList.vue'
import DishManage from '../views/DishManage.vue'
import SetmealManage from '../views/SetmealManage.vue'
import Stats from '../views/Stats.vue'
import CouponManage from '../views/CouponManage.vue'
import StockManage from '../views/StockManage.vue'
import DeliveryManage from '../views/DeliveryManage.vue'
import FinanceReport from '../views/FinanceReport.vue'

Vue.use(VueRouter)

const routes = [
  { path: '/', redirect: '/orders' },
  { path: '/login', name: 'login', component: Login },
  { path: '/orders', name: 'orders', component: OrderList, meta: { requiresAuth: true } },
  { path: '/dishes', name: 'dishes', component: DishManage, meta: { requiresAuth: true } },
  { path: '/setmeals', name: 'setmeals', component: SetmealManage, meta: { requiresAuth: true } },
  { path: '/stats', name: 'stats', component: Stats, meta: { requiresAuth: true } },
  { path: '/coupons', name: 'coupons', component: CouponManage, meta: { requiresAuth: true } },
  { path: '/stock', name: 'stock', component: StockManage, meta: { requiresAuth: true } },
  { path: '/delivery', name: 'delivery', component: DeliveryManage, meta: { requiresAuth: true } },
  { path: '/finance', name: 'finance', component: FinanceReport, meta: { requiresAuth: true } }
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
