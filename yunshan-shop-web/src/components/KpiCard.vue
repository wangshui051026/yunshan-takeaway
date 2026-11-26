<template>
  <div class="kpi" :class="'tone-' + tone">
    <div class="kpi-top">
      <span class="label">{{ label }}</span>
      <span v-if="pulse && active" class="live" aria-hidden="true"></span>
    </div>

    <div class="value-row">
      <span class="value tnum">{{ display }}</span>
      <span v-if="unit" class="unit">{{ unit }}</span>
    </div>

    <div class="hint">
      <slot name="hint">{{ hint }}</slot>
    </div>
  </div>
</template>

<script>
const reducedMotion = typeof window !== 'undefined' &&
  window.matchMedia &&
  window.matchMedia('(prefers-reduced-motion: reduce)').matches

export default {
  name: 'KpiCard',
  props: {
    label: { type: String, required: true },
    value: { type: Number, default: 0 },
    unit: { type: String, default: '' },
    hint: { type: String, default: '' },
    tone: { type: String, default: 'ink' },
    pulse: { type: Boolean, default: false },
    decimals: { type: Number, default: 0 }
  },
  data () {
    return {
      animated: this.value
    }
  },
  computed: {
    display () {
      const value = reducedMotion ? this.value : this.animated
      return Number(value).toFixed(this.decimals)
    },
    active () {
      return this.value > 0
    }
  },
  watch: {
    value (next, prev) {
      if (reducedMotion || next === prev) {
        this.animated = next
        return
      }
      this.countUp(prev, next)
    }
  },
  methods: {
    countUp (from, to) {
      const start = performance.now()
      const duration = 420
      const delta = to - from
      const step = now => {
        const progress = Math.min(1, (now - start) / duration)
        // ease-out-quart，收尾自然
        const eased = 1 - Math.pow(1 - progress, 4)
        this.animated = from + delta * eased
        if (progress < 1) {
          requestAnimationFrame(step)
        } else {
          this.animated = to
        }
      }
      requestAnimationFrame(step)
    }
  }
}
</script>

<style scoped>
.kpi {
  position: relative;
  padding: var(--space-4) var(--space-4) var(--space-3);
  background: var(--surface);
  border: 1px solid var(--line);
  border-radius: var(--r-lg);
  transition: box-shadow var(--dur-2) var(--ease-out-quart), border-color var(--dur-2) var(--ease-out-quart);
}

.kpi:hover {
  border-color: var(--line-strong);
  box-shadow: var(--sh-sm);
}

.kpi-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.label {
  font-size: 12px;
  letter-spacing: 0.08em;
  color: var(--ink-400);
  text-transform: uppercase;
}

.live {
  width: 7px;
  height: 7px;
  border-radius: var(--r-full);
  background: var(--ember-500);
  animation: kpi-pulse 1.9s var(--ease-in-out) infinite;
}

@keyframes kpi-pulse {
  0%, 100% { box-shadow: 0 0 0 0 rgba(200, 69, 43, 0.4); }
  60% { box-shadow: 0 0 0 6px rgba(200, 69, 43, 0); }
}

.value-row {
  display: flex;
  align-items: baseline;
  gap: 6px;
  margin-top: 10px;
}

.value {
  font-family: var(--font-serif);
  font-size: clamp(26px, 3vw, 34px);
  line-height: 1;
  font-weight: 600;
  letter-spacing: -0.02em;
  color: var(--ink-900);
}

.unit {
  font-size: 12px;
  color: var(--ink-400);
}

.hint {
  margin-top: 8px;
  font-size: 12px;
  color: var(--ink-400);
  min-height: 17px;
}

/* 待接单卡片：唯一强调色，视线第一落点 */
.tone-ember {
  background: linear-gradient(180deg, var(--ember-050) 0%, var(--surface) 78%);
  border-color: rgba(200, 69, 43, 0.22);
}

.tone-ember .label {
  color: var(--ember-700);
}

.tone-ember .value {
  color: var(--ember-600);
}

.tone-ok .value {
  color: var(--ok-700);
}

.tone-info .value {
  color: var(--info-700);
}
</style>
