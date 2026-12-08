/**
 * 页面切换过渡。
 *
 * 为什么单独抽出来：两个 Web 端（shop / admin）都需要同一套，
 * 而 Vue 2 的 <transition> 只能包在 router-view 外面，
 * 与其在 App.vue 里重复写两遍，不如共用一份。
 *
 * 设计依据（2025 B 端动效趋势）：
 * - 「引导转场」：切页要能感知方向，不是硬切
 * - 进慢出快（250ms in / 140ms out）：离开要利索，进入要稳
 * - 只用 opacity + transform：GPU 合成，不触发 layout
 * - 尊重 prefers-reduced-motion（在 motion.css 里统一处理）
 *
 * 用法：
 *   <transition name="ys-page" mode="out-in">
 *     <router-view :key="$route.path" />
 *   </transition>
 *
 * 注意 `:key="$route.path"` 必须有，否则同组件不同路由时 Vue 会复用实例，
 * 过渡不会触发。
 */

export const PAGE_TRANSITION_NAME = 'ys-page'

/** 判断当前环境是否要求减少动效（SSR 安全） */
export function prefersReducedMotion () {
  if (typeof window === 'undefined' || !window.matchMedia) return false
  return window.matchMedia('(prefers-reduced-motion: reduce)').matches
}

/**
 * 过渡时长（毫秒），供 JS 侧同步（如等待过渡结束再滚动）。
 * 与 motion.css 里的 --duration-fast / 140ms 保持一致。
 */
export const PAGE_TRANSITION_MS = { enter: 250, leave: 140 }

export default {
  PAGE_TRANSITION_NAME,
  PAGE_TRANSITION_MS,
  prefersReducedMotion
}
