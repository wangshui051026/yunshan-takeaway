<template>
  <div class="ys-skeleton-host" :class="'v-' + variant" aria-hidden="true">
    <!-- 表格骨架：最常需要的地方 -->
    <template v-if="variant === 'table'">
      <div v-for="r in rows" :key="'r' + r" class="sk-row">
        <span
          v-for="(w, c) in colWidths"
          :key="'c' + c"
          class="ys-skeleton sk-cell"
          :style="{ width: w }"
        ></span>
      </div>
    </template>

    <!-- 卡片骨架：KPI / 统计块 -->
    <template v-else-if="variant === 'card'">
      <div v-for="c in rows" :key="'c' + c" class="ys-skeleton sk-card"></div>
    </template>

    <!-- 图表骨架：柱子高低错落，比灰块更像图表 -->
    <template v-else-if="variant === 'chart'">
      <div class="sk-chart">
        <span
          v-for="(h, i) in bars"
          :key="'b' + i"
          class="ys-skeleton sk-bar"
          :style="{ height: h + '%', '--i': i }"
        ></span>
      </div>
    </template>

    <!-- 列表骨架：图片 + 两行文字 -->
    <template v-else-if="variant === 'list'">
      <div v-for="r in rows" :key="'l' + r" class="sk-list-row">
        <span class="ys-skeleton sk-thumb"></span>
        <span class="sk-lines">
          <span class="ys-skeleton sk-line" style="width: 52%"></span>
          <span class="ys-skeleton sk-line" style="width: 34%"></span>
        </span>
        <span class="ys-skeleton sk-pill"></span>
      </div>
    </template>

    <!-- 通用文字骨架 -->
    <template v-else>
      <span
        v-for="r in rows"
        :key="'t' + r"
        class="ys-skeleton ys-skeleton-line"
        :style="{ width: r === rows ? '58%' : '100%' }"
      ></span>
    </template>
  </div>
</template>

<script>
/**
 * 骨架屏。
 *
 * 为什么需要：加载时给「结构轮廓」比转圈更能降低认知负荷 ——
 * 用户知道马上会出现什么形状的内容，等待感更短。
 * 这是 2025 B 端仪表盘的标配（钉钉趋势里叫「减少干扰、提供替代方案」）。
 *
 * 与 spinner 的分工：
 * - 首屏 / 整块内容替换 → 骨架屏（知道最终形状）
 * - 局部操作（按钮提交）→ 按钮内 spinner（形状不变，只等结果）
 *
 * 无障碍：容器带 aria-hidden，读屏器不会把孩子念成内容。
 * 真正的 loading 语义由外层负责（aria-busy / role=status）。
 */
export default {
  name: 'SkeletonBlock',
  props: {
    /** table | card | chart | list | text */
    variant: { type: String, default: 'text' },
    /** 行数 / 卡片数 */
    rows: { type: Number, default: 4 },
    /** table 专用：每列宽度 */
    colWidths: {
      type: Array,
      default: () => ['22%', '26%', '14%', '12%', '14%']
    }
  },
  computed: {
    /**
     * 图表骨架的柱高：
     * 用固定序列而非随机数 —— 随机会在每次渲染抖动，看起来像 bug。
     */
    bars () {
      return [38, 62, 47, 78, 55, 88, 42, 70, 58, 92, 50, 66]
    }
  }
}
</script>

<style scoped>
.ys-skeleton-host {
  width: 100%;
}

/* ---------- 表格 ---------- */
.sk-row {
  display: flex;
  align-items: center;
  gap: var(--space-4, 16px);
  padding: 14px 16px;
  border-bottom: 1px solid var(--line-soft, #f0e8dc);
}

.sk-row:last-child {
  border-bottom: 0;
}

.sk-cell {
  height: 13px;
  border-radius: 4px;
  flex-shrink: 0;
}

/* ---------- 卡片 ---------- */
.sk-card {
  height: 112px;
  border-radius: var(--r-lg, 12px);
  margin-bottom: var(--space-4, 16px);
}

.sk-card:last-child {
  margin-bottom: 0;
}

/* ---------- 图表 ---------- */
.sk-chart {
  display: flex;
  align-items: flex-end;
  gap: 10px;
  height: 190px;
  padding: 12px 4px;
}

.sk-bar {
  flex: 1;
  border-radius: 4px 4px 0 0;
  /* 每根柱子错开飘，像「正在画」而不是「静态灰块」 */
  animation-delay: calc(var(--i, 0) * 60ms);
}

/* ---------- 列表 ---------- */
.sk-list-row {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 16px;
  border-bottom: 1px solid var(--line-soft, #f0e8dc);
}

.sk-list-row:last-child {
  border-bottom: 0;
}

.sk-thumb {
  width: 44px;
  height: 44px;
  border-radius: var(--r-sm, 8px);
  flex-shrink: 0;
}

.sk-lines {
  display: flex;
  flex-direction: column;
  gap: 8px;
  flex: 1;
}

.sk-line {
  height: 11px;
  border-radius: 4px;
}

.sk-pill {
  width: 56px;
  height: 22px;
  border-radius: var(--r-full, 999px);
  flex-shrink: 0;
}

@media (prefers-reduced-motion: reduce) {
  .sk-bar {
    animation: none;
  }
}
</style>
