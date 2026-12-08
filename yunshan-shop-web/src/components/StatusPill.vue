<template>
  <span class="pill" :class="['tone-' + meta.tone, { 'is-pulse': pulse }]">
    <i class="dot" aria-hidden="true"></i>
    <span class="text">{{ meta.text }}</span>
  </span>
</template>

<script>
const MAP = {
  1: { text: '待付款', tone: 'neutral' },
  2: { text: '待接单', tone: 'warn' },
  3: { text: '已接单', tone: 'info' },
  4: { text: '派送中', tone: 'dark' },
  5: { text: '已完成', tone: 'ok' },
  6: { text: '已取消', tone: 'neutral' },
  7: { text: '已退款', tone: 'danger' }
}

export default {
  name: 'StatusPill',
  props: {
    status: { type: [Number, String], required: true },
    pulse: { type: Boolean, default: false }
  },
  computed: {
    meta () {
      return MAP[Number(this.status)] || { text: '状态' + this.status, tone: 'neutral' }
    }
  }
}
</script>

<style scoped>
.pill {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 24px;
  padding: 0 10px;
  border-radius: var(--r-full);
  font-size: 12px;
  font-weight: 600;
  letter-spacing: 0.01em;
  white-space: nowrap;
}

.dot {
  width: 6px;
  height: 6px;
  border-radius: var(--r-full);
  background: currentColor;
}

.tone-neutral {
  background: var(--neutral-050);
  color: var(--ink-500);
}

.tone-warn {
  background: var(--warn-050);
  color: var(--warn-700);
}

.tone-info {
  background: var(--info-050);
  color: var(--info-700);
}

.tone-dark {
  background: var(--ink-900);
  color: #f6f2ec;
}

.tone-ok {
  background: var(--ok-050);
  color: var(--ok-700);
}

.tone-danger {
  background: var(--danger-050);
  color: var(--danger-700);
}

/* 待接单：轻微呼吸，提示「还有活没干」 */
.is-pulse .dot {
  animation: pulse-dot 2s var(--ease-in-out) infinite;
}

@keyframes pulse-dot {
  0%, 100% { box-shadow: 0 0 0 0 rgba(154, 91, 11, 0.35); }
  50% { box-shadow: 0 0 0 4px rgba(154, 91, 11, 0); }
}
</style>
