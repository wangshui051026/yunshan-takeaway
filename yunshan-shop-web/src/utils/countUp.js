/**
 * 数字滚动（count-up）。
 *
 * 为什么需要：仪表盘里金额/单量是核心信息，直接出现一个静态数字，
 * 用户看不出「这次刷新数据变了吗」。从 0 涨到实际值 + 缓动，
 * 既提供了「数据在更新」的确认，也是 B 端动效里性价比最高的一个。
 *
 * 设计取舍：
 * - 用 requestAnimationFrame 而非 setInterval：跟着屏幕刷新，不丢帧
 * - 默认 640ms：短于人对「动画」的忍耐阈值，长于「看清变化」的下限
 * - 尊重 prefers-reduced-motion：用户要求减少动效时直接给终值
 * - 小数位可配：金额要 2 位，单量要 0 位
 *
 * 用法（Vue 2）：
 *   data () { return { shownAmount: 0 } },
 *   watch: {
 *     amount (v) { this.animTarget = v }
 *   },
 *   mounted () {
 *     this.$countUp({
 *       from: 0,
 *       to: this.amount,
 *       duration: 640,
 *       decimals: 2,
 *       onUpdate: v => { this.shownAmount = v }
 *     })
 *   }
 *
 * 或者用下面的 countUpTo 直接改 data 上的字段。
 */

/** 缓动：先快后慢，收尾柔和（和 tokens.css 的 --ease-smooth-out 一致） */
function easeOutQuint (t) {
  return 1 - Math.pow(1 - t, 5)
}

/**
 * 把一个数值从 from 滚到 to。
 * @returns {Function} 取消函数（组件销毁时调用，避免野回调）
 */
export function countUp ({ from = 0, to = 0, duration = 640, decimals = 0, onUpdate, onDone }) {
  const reduceMotion = typeof window !== 'undefined' &&
    window.matchMedia &&
    window.matchMedia('(prefers-reduced-motion: reduce)').matches

  const fmt = v => Number(v).toFixed(decimals)

  // 减少动效 / 目标与起点相同：直接给终值
  if (reduceMotion || from === to) {
    if (onUpdate) onUpdate(fmt(to))
    if (onDone) onDone(fmt(to))
    return () => {}
  }

  let raf = 0
  let cancelled = false
  const start = performance.now()
  const delta = to - from

  const tick = now => {
    if (cancelled) return
    const elapsed = now - start
    const t = Math.min(elapsed / duration, 1)
    const value = from + delta * easeOutQuint(t)
    if (onUpdate) onUpdate(fmt(value))
    if (t < 1) {
      raf = requestAnimationFrame(tick)
    } else if (onDone) {
      onDone(fmt(to))
    }
  }

  raf = requestAnimationFrame(tick)

  return () => {
    cancelled = true
    if (raf) cancelAnimationFrame(raf)
  }
}

/**
 * Vue 2 插件形式：this.$countUp(...)
 */
export default {
  install (Vue) {
    Vue.prototype.$countUp = countUp
  }
}

/**
 * 简易 mixin：给组件一个 this.animateNumber(field, to, options)。
 * 会自动带上前一次动画的取消逻辑，避免快速切换时多个动画打架。
 */
export const countUpMixin = {
  created () {
    this.__countUpCancels = {}
  },
  beforeDestroy () {
    Object.values(this.__countUpCancels || {}).forEach(fn => fn && fn())
    this.__countUpCancels = {}
  },
  methods: {
    animateNumber (field, to, options = {}) {
      const key = field
      if (this.__countUpCancels[key]) this.__countUpCancels[key]()
      const from = Number(this[field]) || 0
      this.__countUpCancels[key] = countUp({
        from,
        to: Number(to) || 0,
        duration: options.duration || 640,
        decimals: options.decimals != null ? options.decimals : 0,
        onUpdate: v => {
          // 用字符串写入，保留 decimals 位；展示由模板决定
          this[field] = options.asNumber === false ? v : Number(v)
          if (options.raw) this[options.raw] = v
        },
        onDone: options.onDone
      })
    }
  }
}
