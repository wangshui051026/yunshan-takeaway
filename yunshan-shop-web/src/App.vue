<template>
  <div id="app">
    <transition name="ys-page" mode="out-in">
      <router-view :key="$route.path" />
    </transition>
    <ToastHost />
  </div>
</template>

<script>
import ToastHost from './components/ToastHost.vue'

export default {
  name: 'App',
  components: { ToastHost }
}
</script>
