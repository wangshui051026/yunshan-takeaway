# UI 动效与视觉设计说明

- 版本：v3（2025-12-08）
- 适用：`yunshan-shop-web`（8081）、`yunshan-admin-web`（8082）
- 配套：[`design-system.md`](design-system.md)（色彩与排版基线）

> 本文说明**动效为什么这么做**。视觉 token 在 `design-system.md`，
> 动效实现分三处：`src/styles/motion.css`（CSS 层）、
> `src/utils/countUp.js`（数字滚动）、`src/utils/pageTransition.js`（路由过渡）。

---

## 一、设计依据（来自 2025 B 端趋势调研）

| 来源 | 核心观点 | 落到了哪里 |
|---|---|---|
| [钉钉 2025 B 端设计趋势：动效](https://uisdc.com/2025-tob-design-trend-5) | 动效不是装饰，是**操作确定性**；要降认知负荷 | 按钮按压缩放、骨架屏、状态脉冲 |
| [Motion Design for Dashboards](https://medium.com/@neuralforge/motion-design-for-dashboards-7-patterns-for-data-interfaces-0ea4e49a65cc) | 四条原则：引导转场 / 一致性 / 微交互建信任 / 空间连续 | 页面过渡、统一时长体系、数字滚动、行 hover 引导线 |
| [MDN View Transitions](https://developer.mozilla.org/en-US/docs/Web/CSS/Reference/Properties/view-transition-name) | Baseline 2025（Chrome 109+ / Safari 18+），不支持时安全降级 | `@view-transition` + `::view-transition-*` |
| [Micro-Interactions for Enterprise Web](https://invision-graphics.com/post/microinteractions-the-secret-sauce-behind-delightful-enterprise-web-experiences) | 反馈窗口 300–500ms；只动 transform/opacity | 所有 duration token 与 GPU 合成属性 |
| [2025 UI 趋势：Bento Grid](https://yijunzhao.cn/archives/current-mainstream-ui-design-trends-analysis) | 数据仪表盘主流布局，信息块独立可扫读 | `.ys-bento` 12 栅格 + `.ys-stat` |

---

## 二、三条硬规则

写任何动效前先过这三条，不过就不要写：

### 1. 只动 `transform` / `opacity` / `clip-path`

这三个属性由合成器处理，不触发 layout / paint。
动 `width` / `height` / `top` / `left` 会让浏览器每帧重排，
列表一长就掉帧。

```css
/* 对：合成层动画 */
.card:hover { transform: translateY(-2px); }
/* 错：触发布局 */
.card:hover { top: -2px; }
```

### 2. 每个动效 150–400ms

人对「操作反馈」的感知窗口是 300–500ms。
短于 150ms 感觉像没动，长于 400ms 会被认为卡。

**离开比进入快**（250ms in / 140ms out）：
用户已经决定离开，不需要再等动画结束。

### 3. 一律尊重 `prefers-reduced-motion`

```css
@media (prefers-reduced-motion: reduce) {
  *, *::before, *::after {
    animation-duration: 0.01ms !important;
    transition-duration: 0.01ms !important;
  }
}
```

这不是可选项。前庭功能障碍用户会因动画产生眩晕。
JS 侧（`countUp.js`）也读同一个媒体查询，直接给终值。

---

## 三、动效清单与实际接入情况

**这一版只保留「真的被页面用上」的动效。** 写过但没接上的类已删除 ——
死代码比没有更糟，后面的人会以为它在生效。

| # | 动效 | 类名 | 实际用在哪 | 备注 |
|---|---|---|---|---|
| 1 | 卡片入场上浮 | `.rise` | KpiCard、各页卡片 | **来自 base.css（W7 就有），不是本次新增** |
| 2 | 数字弹入 | `.pop` | KPI 数字 | 同上 |
| 3 | 订单行增删过渡 | `transition-group name="row"` | OrderList | 同上 |
| 4 | 骨架屏 | `.ys-skeleton` | `SkeletonBlock.vue` | 本次新增 |
| 5 | 排行条横向生长 | `.ys-hbar` | Stats 的 `.rank-fill` ×2 | 本次新增 |
| 6 | 路由切换 | `.ys-page-*` | 两端 App.vue | 本次新增 |
| 7 | View Transitions | `::view-transition-*` | 同上，浏览器原生 | 本次新增 |
| 8 | 状态变化脉冲 | `.ys-pulse-once` | OrderList 状态刚变的行 | 本次新增 |
| 9 | 来单强调 | `.ys-new-order` | OrderList | 本次新增 |
| 10 | 按钮按压 | `.ys-pressable` | 商家端 9 处 + 后台端 7 处按钮 | 本次新增 |

### 写完之后被删掉的（记录原因，避免重复踩）

**SVG 柱状图入场动画**：原本给 Stats 的柱子加了 `scaleY(0) → scaleY(1)`。
删掉的原因写在 `Stats.vue` 的注释里，是更早的开发者留下的：

> 不做入场动画：SVG transform 动画一旦被挂起（后台页签 / 省电 / 截图）
> 会把柱子停在 scaleY(0)，整张图变空白 —— 数据图必须无条件可读。

这话是对的。`animation-fill-mode: both` 时，动画未开始或被挂起的状态
就是 `from` 帧，柱子直接不可见。**数据图不能因为动画没跑就变空白。**

所以：SVG 柱状图不做入场动画（只保留 hover 变色）；
HTML 的横向条可以做 —— 它是真实 DOM，宽度由内联 `style` 决定，
动画挂起时最坏显示 0 宽，但旁边的数字仍可读，信息不丢。

**重复实现的 `ys-rise` / `ys-row-in` / `ys-number` / `ys-bento` 等**：
写完发现 `base.css` 里已有 `.rise` / `.pop` /
`transition-group`，重复的类只会让后续维护者困惑「到底哪个生效」。
已全部删除。

---

## 三之二、怎么验证动效真的生效

**这一步不能省。** 加了类、构建通过，不代表它出现在渲染结果里。
常见失效原因：类名拼错、被 scoped CSS 覆盖、`:class` 表达式静默为 false。

```bash
# 用 CDP 打开真实页面，把目标元素的 class 和 computedStyle 打出来
node tools/verify_motion.js --url http://localhost:8081 --token <TOKEN> --path "/#/stats"
```

实测输出（2026-12-08）：

```
=== 动效挂载检查 (/#/stats) ===
  ANIM  排行条 ys-hbar
         class="rank-fill ys-hbar"
         animation=ys-hbar-grow 0.56s
```

三条规则在真实 DOM 上的 computedStyle：

| 类 | animation / transition |
|---|---|
| `ys-pulse-once` | `animation: ys-pulse-once 0.7s` |
| `ys-pressable` | `transition: transform 0.08s, box-shadow 0.15s, background-color 0.15s, color 0.15s` |
| `ys-new-order` | `animation: ys-new-order` |

### ⚠️ 无头 Chrome 的一个坑

`--headless=new` 默认把 `prefers-reduced-motion` 报成 **reduce**，
导致所有动画被无障碍规则关掉，看起来像「动效没生效」。

验证前必须先覆盖：

```js
await send('Emulation.setEmulatedMedia', {
  features: [{ name: 'prefers-reduced-motion', value: 'no-preference' }]
})
```

**这不是 bug，是无障碍在起作用。** 实测在 `reduce` 模式下
`.rank-fill` 的 `animation-name` 正确变成 `none`，符合预期。

---

## 四、时长与缓动体系

统一在 `tokens.css` 里定义，组件不许写死数字：

| Token | 值 | 用在哪 |
|---|---|---|
| `--duration-micro` | 80ms | hover 变色、按压 |
| `--duration-quick` | 150ms | 小状态切换 |
| `--duration-fast` | 250ms | 页面进入、卡片位移 |
| `--duration-medium` | 350ms | 较大块的进出 |
| `--duration-slow` | 400ms | 抽屉、弹层 |

缓动：

| Token | 曲线 | 语义 |
|---|---|---|
| `--ease-smooth-out` | `cubic-bezier(0.22, 1, 0.36, 1)` | 主力曲线，收尾柔和 |
| `--ease-out` | `cubic-bezier(0, 0, 0.2, 1)` | 离开 |
| `--ease-bounce` | `cubic-bezier(0.34, 1.36, 0.64, 1)` | 极少数强调（如成功勾选） |

**只有主力曲线和离开曲线是常用的**，bounce 用多了会显得廉价。

---

## 五、数字滚动怎么用

```vue
<template>
  <span class="ys-number">{{ shownRevenue }}</span>
</template>

<script>
export default {
  data () {
    return { revenue: 0, shownRevenue: '0.00' }
  },
  watch: {
    revenue (next) {
      this.$countUp({
        from: Number(this.shownRevenue),
        to: next,
        duration: 640,
        decimals: 2,
        onUpdate: v => { this.shownRevenue = v }
      })
    }
  }
}
</script>
```

或者用 mixin：

```js
import { countUpMixin } from '../utils/countUp'

export default {
  mixins: [countUpMixin],
  mounted () {
    this.animateNumber('revenueDisplay', 1957, { decimals: 2 })
  }
}
```

### 三个注意点

1. **`duration` 默认 640ms**，比分页过渡长——数字是主角，值得多停一会儿
2. **快速切换会打架**：`animateNumber` 会先取消上一次动画，不要自己管
3. **减少动效时直接给终值**：不要「滚动 0.01ms」，那会让值从 0 直接跳到终值时闪一下

---

## 六、骨架屏怎么用

```vue
<template>
  <SkeletonBlock v-if="loading" variant="table" :rows="5" />
  <OrderTable v-else :rows="orders" />
</template>
```

五种形态：

| variant | 形状 | 用在哪 |
|---|---|---|
| `table` | 等宽行 + 若干列 | 表格首屏 |
| `card` | 等高块 | KPI 卡片组 |
| `chart` | 高低错落的柱 | 图表区 |
| `list` | 缩略图 + 两行文字 + 胶囊 | 订单/菜品列表 |
| `text` | 宽度递减的文字行 | 详情页段落 |

**柱高用固定序列不用随机数**：随机会每次渲染抖动，看起来像 bug。

---

## 七、页面过渡

```vue
<!-- App.vue -->
<transition name="ys-page" mode="out-in">
  <router-view :key="$route.path" />
</transition>
```

**`:key="$route.path"` 必须有**。没有的话，切到同组件不同路由时
Vue 会复用实例，过渡不触发。

同时 `motion.css` 里开了 `@view-transition { navigation: auto; }`，
支持 View Transitions 的浏览器会有额外的整页交叉溶解；
不支持的浏览器（Firefox）直接降级为无动画切换，不会报错。

---

## 八、无障碍

| 措施 | 实现 |
|---|---|
| 减少动效 | `prefers-reduced-motion` 全局覆盖 + JS 侧读同一查询 |
| 骨架屏不念内容 | 容器 `aria-hidden="true"`，语义由外层 `aria-busy` 负责 |
| 焦点可见 | `.ys-focusable:focus-visible` 带 2px outline |
| 动画不阻塞操作 | 所有过渡都不设 `pointer-events: none` 于交互元素 |

---

## 九、性能

构建产物（v3）：

| 端 | JS (gzip) | CSS (gzip) |
|---|---|---|
| shop-web | 72 KB | 15 KB |
| admin-web | 66 KB | 12 KB |

`motion.css` 约 4 KB（gzip 后 ~1.2 KB），全是 transform/opacity 动画，
**没有引入任何动画库**（GSAP / anime.js / Framer Motion 都在 20KB+ 起）。

**为什么不用动画库**：本项目需要的动效（进场、过渡、脉冲、数字滚动）
用 CSS + 一个 90 行的 rAF 函数就能覆盖。引库的收益抵不上包体积与维护成本。

---

## 十、这一轮顺带修的 bug

### Bug：商家端首屏 400

| 项 | 内容 |
|---|---|
| 现象 | 商家端打开就弹「服务异常（400）」，但列表能正常显示 |
| 真实请求 | `GET /api/shop/order/list?status[size]=50&status[size]=50` |
| 根因 | `listOrders(status)` 只接收状态字符串；调用方写 `listOrders({ size: 50 })`，对象被当成 status，axios 序列化成嵌套参数 |
| 为什么难发现 | 列表是空的，用户以为「没有订单」，不会去查那条 toast |
| 修法 | `listOrders` 改成接收 options 对象 `{status, size, cursor}` |
| 附带发现 | 后端 `parseStatusList` 注释写「非法值当不筛」，代码却抛 400 —— 注释与实现不一致 |
| 后端修法 | 非法片段跳过、越界值（<1 或 >7）也跳过，真正实现「不筛」 |
| 回归保护 | 新增 `ShopOrderListParamTest` 3 例（合法组合 / 嵌套参数 / 超上限钳制 / 非法值兜底） |

**这条 bug 的教训**：截图上的 toast 说「服务异常（400）」但不说哪个请求。
用 CDP 的 Network 域抓包才看到真实 URL —— 见 `tools/net_probe.js`。

---

## 十一、怎么验证动效生效

```bash
# 1. 起 dev server
cd yunshan-shop-web && npm run serve      # 8081
cd yunshan-admin-web && npm run serve     # 8082

# 2. 人工看
#    - 切页面：应该有 250ms 的上浮入场
#    - 表格首屏：骨架屏 → 内容
#    - KPI 数字：从 0 涨上去
#    - 按钮按下：轻微缩放

# 3. 无头截图（看不到动效，但能确认布局没坏）
node tools/ui_shot.js --url http://localhost:8081 --token <TOKEN> --path "/#/orders" --out .ui-shots/a.png

# 4. 抓网络（确认没有 4xx）
node tools/net_probe.js --url http://localhost:8081 --token <TOKEN> --path "/#/orders"
```

### 减少动效怎么测

Chrome DevTools → Rendering → Emulate CSS media feature `prefers-reduced-motion: reduce`。
开启后所有动画应立即消失，页面功能不受影响。

---

*本文档与 `motion.css` 同步维护。新增动效类时必须在本文件第三节登记。*
