<template>
  <div class="toast-host" aria-live="polite" aria-atomic="false">
    <transition-group name="toast" tag="div" class="toast-stack">
      <div v-for="item in items" :key="item.id" class="toast" :class="'is-' + item.type" role="status">
        <span class="dot" aria-hidden="true"></span>
        <span class="text">{{ item.message }}</span>
        <button class="close" aria-label="关闭提示" @click="close(item.id)">×</button>
      </div>
    </transition-group>
  </div>
</template>

<script>
import { toastState, dismissToast } from '../utils/toast'

export default {
  name: 'ToastHost',
  computed: {
    items () {
      return toastState.items
    }
  },
  methods: {
    close (id) {
      dismissToast(id)
    }
  }
}
</script>

<style scoped>
.toast-host {
  position: fixed;
  top: 18px;
  left: 0;
  right: 0;
  z-index: var(--z-toast);
  display: flex;
  justify-content: center;
  pointer-events: none;
}

.toast-stack {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
}

.toast {
  pointer-events: auto;
  display: flex;
  align-items: center;
  gap: 10px;
  min-height: 44px;
  padding: 10px 12px 10px 14px;
  background: var(--ink-900);
  color: #fdfbf8;
  border-radius: var(--r-full);
  box-shadow: var(--sh-lg);
  font-size: 13px;
  font-weight: 500;
  max-width: min(560px, calc(100vw - 32px));
}

.dot {
  width: 7px;
  height: 7px;
  border-radius: var(--r-full);
  flex: none;
  background: var(--ink-300);
}

.is-success .dot {
  background: #4ade9b;
}

.is-error .dot {
  background: #ff8a75;
}

.is-info .dot {
  background: #f3c48b;
}

.text {
  flex: 1;
  line-height: 1.35;
}

.close {
  flex: none;
  width: 24px;
  height: 24px;
  margin-left: 2px;
  border-radius: var(--r-full);
  color: rgba(253, 251, 248, 0.55);
  font-size: 16px;
  line-height: 1;
  display: grid;
  place-items: center;
  transition: background-color var(--dur-1) var(--ease-out-quart), color var(--dur-1) var(--ease-out-quart);
}

.close:hover {
  background: rgba(253, 251, 248, 0.12);
  color: #fff;
}

.toast-enter-active {
  transition: transform var(--dur-3) var(--ease-out-expo), opacity var(--dur-2) var(--ease-out-quart);
}

.toast-leave-active {
  transition: transform var(--dur-2) var(--ease-in-quad), opacity var(--dur-2) var(--ease-in-quad);
  position: absolute;
}

.toast-enter {
  transform: translateY(-12px) scale(0.98);
  opacity: 0;
}

.toast-leave-to {
  transform: translateY(-8px) scale(0.98);
  opacity: 0;
}
</style>
