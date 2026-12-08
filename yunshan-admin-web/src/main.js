import Vue from 'vue'
import App from './App.vue'
import router from './router'
import './styles/tokens.css'
import './styles/base.css'
import './styles/motion.css'
import countUpPlugin from './utils/countUp'

Vue.config.productionTip = false
Vue.use(countUpPlugin)

new Vue({
  router,
  render: h => h(App)
}).$mount('#app')
