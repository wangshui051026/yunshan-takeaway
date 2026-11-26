<template>
  <div class="kpi rise" :class="'tone-' + tone" :style="{ '--i': index }">
    <span class="accent-line" aria-hidden="true"></span>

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
    decimals: { type: Number, default: 0 },
    /** 入场错开序号，父级按 v-for 下标传入 */
    index: { type: Number, default: 0 }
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
  background: var(--card);
  border: 1px solid var(--card-border);
  border-radius: var(--r-lg);
  overflow: hidden;
  /* 悬停时位移与阴影一起变，才像"被拿起来" */
  transition:
    transform var(--duration-fast) var(--ease-smooth-out),
    box-shadow var(--duration-fast) var(--ease-smooth-out),
    border-color var(--duration-fast) var(--ease-smooth-out);
}

.kpi:hover {
  transform: translateY(-2px);
  border-color: var(--line);
  box-shadow: var(--sh-md);
}

/* 顶部一道发丝光：不用阴影也能看出"这是张卡片" */
.accent-line {
  position: absolute;
  inset: 0 0 auto;
  height: 1px;
  background: linear-gradient(
    90deg,
    transparent,
    rgba(20, 17, 14, 0.1) 22%,
    rgba(20, 17, 14, 0.1) 78%,
    transparent
  );
}

.kpi-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.label {
  font-size: var(--fs-xs);
  letter-spacing: 0.1em;
  font-weight: 600;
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
  0%, 100% { box-shadow: 0 0 0 0 rgba(200, 69, 43, 0.42); }
  60% { box-shadow: 0 0 0 7px rgba(200, 69, 43, 0); }
}

.value-row {
  display: flex;
  align-items: baseline;
  gap: 6px;
  margin-top: 12px;
}

.value {
  font-family: var(--font-serif);
  font-size: clamp(30px, 3.4vw, 40px);
  line-height: 1;
  font-weight: 600;
  letter-spacing: -0.03em;
  color: var(--ink-900);
}

.unit {
  font-size: var(--fs-sm);
  color: var(--ink-400);
}

.hint {
  margin-top: 10px;
  font-size: var(--fs-sm);
  color: var(--ink-400);
  min-height: 17px;
}

/* 待接单卡片：唯一强调色，视线第一落点 */
.tone-ember {
  background:
    radial-gradient(120% 90% at 100% 0%, rgba(200, 69, 43, 0.14), transparent 58%),
    var(--card);
  border-color: rgba(200, 69, 43, 0.26);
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
