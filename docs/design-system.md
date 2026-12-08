# 云膳 · 设计系统 v2

> 三端（商家端 / 后台端 / 顾客端小程序）共用一套语汇。
> 改样式前先读这一页，不要在组件里写死色值与缓动。

## 一、为什么是这套

v1 的问题是"安静得没有层级"：暖纸底、1px 边框、几乎没有阴影，卡片和背景贴在一起，
一屏看下来所有信息一样重。v2 只做三件事，但都影响观感：

1. **shadcn/ui 定骨架**——语义 token（背景/前景成对）、单源圆角、1px 边框分层、
   浮层才上阴影。解决"组件各写各的颜色"。
2. **transitions.dev 管动效**——时长/缓动/位移/模糊全部 token 化，铁律是**进慢出快**，
   签名手法是 **blur 交叉溶解**（位移 + 2~3px 模糊，而不是生硬的淡入）。
3. **Rare UI 只点一处睛**——每页最多一个"环境光"或"数字滚动"。
   稀有价值来自稀缺，满屏都亮等于都不亮。

## 二、Token 结构（唯一来源）

| 文件 | 作用 |
|---|---|
| `yunshan-shop-web/src/styles/tokens.css` | 商家端 |
| `yunshan-admin-web/src/styles/tokens.css` | 后台端（与上面**同内容拷贝**） |
| `yunshan-miniprogram/app.wxss` 的 `page {}` | 小程序（rpx 单位，变量名一致） |

三处变量名保持一致；改配色/间距要三处一起改（两套独立 bundle，暂未抽共享包）。

### 1. 语义层（组件只引用这一层）

```css
--bg / --fg / --fg-muted          /* 页面底与正文 */
--card / --card-fg / --card-border /* 抬升表面 */
--muted / --muted-fg              /* 弱化表面与次级文字 */
--primary / --primary-fg          /* 朱橙，只给需要动作的地方 */
--accent / --accent-fg            /* 浅朱橙，hover/选中 */
--border / --input / --ring       /* 边框、输入框、焦点环 */
--chart-1..5                      /* 图表与状态色板 */
```

### 2. 圆角单源派生

```css
--radius: 12px;
--r-sm: calc(var(--radius) * 0.66);
--r-md: calc(var(--radius) * 0.86);
--r-lg: var(--radius);
--r-xl: calc(var(--radius) * 1.5);
--r-2xl: calc(var(--radius) * 2);
```

### 3. 阴影分 4 级 + 品牌光

`--sh-xs`（静态卡）→ `--sh-sm`（可交互卡）→ `--sh-md`（悬停抬起）→ `--sh-lg`（深色带/抽屉）。
`--sh-ember` / `--sh-ember-lg` 只给主按钮与强调元素，**不要给普通卡片**。

### 4. 动效

```css
--duration-stagger 40ms / micro 80 / quick 150 / fast 250 / medium 350 / slow 400 / very-slow 500
--ease-smooth-out cubic-bezier(.22,1,.36,1)   /* 万金油 */
--ease-bounce cubic-bezier(.34,1.36,.64,1)    /* 开关、加号 */
--blur-small 2px / --blur-medium 3px          /* 交叉溶解用 */
--distance-micro 4 / small 6 / base 8 / medium 12
```

旧名 `--dur-1..4`、`--ease-out-quart`、`--ease-out-expo` 仍保留并映射到新体系，
老组件不用改，但**新代码只用新名**。

## 三、三端的共同骨架

**深色控制带 + 暖纸内容区**。这是 v2 最显眼的改变：

| 端 | 深色带里放什么 |
|---|---|
| 商家端 | 待接单大数字（`clamp(44px,5.6vw,72px)` 衬线）+ 实时徽标 + 刷新控件 |
| 后台端 | 标题 + 4 个指标（发丝线分隔，不用卡片） |
| 小程序 | 门店卡（暖光 + 营业中徽标） |

深色带统一配方：

```css
background:
  radial-gradient(120% 150% at 88% 4%, #2b2119 0%, transparent 56%),
  linear-gradient(180deg, #1c1712 0%, var(--ink-900) 58%, #0f0c09 100%);
box-shadow: var(--sh-lg), inset 0 1px 0 rgba(255,255,255,.06);
isolation: isolate;   /* 让 z-index:-1 的光晕留在带内 */
```

**光晕（点睛）**：一团 `radial-gradient` 朱橙 + `blur(26~44px)` + 20s 缓慢漂移。
每屏只此一处，且必须能被 `prefers-reduced-motion` 冻住。

## 四、动效清单

| 位置 | 效果 | 参数 |
|---|---|---|
| 页面/卡片入场 | `rise-in`：上移 12px + blur 3px | `--duration-slow` + `--ease-smooth-out` |
| 列表错开 | `.stagger` / `:style="{'--i':i}"`，每项 +40~72ms | `--duration-stagger` |
| KPI 数字 | 计数滚动（`requestAnimationFrame` + ease-out-quart，420ms） | 见 `KpiCard.vue` |
| 后台指标 | `digit-pop`：位移 + 缩放 0.96 + blur 2px | `--duration-very-slow` |
| 柱状图 | 每根柱 `scaleY(0→1)`，按 index 依次 45ms | `--duration-slow` |
| 状态条/热销条 | `scaleX` + `transition-delay` 阶梯 | `--duration-slow` |
| 开关 | 带过冲的位移 | `--ease-bounce` |
| 按钮 | 悬停上移 1px + 品牌光加深；按下 `scale(.97)` | `--duration-quick` |
| 骨架 | 光带扫过（`shimmer-sweep`），不再整块呼吸 | `--ease-linear` |

## 五、红线

1. **不要在组件里写死色值**，一律走 token；确需一次性的透明叠色，用 `rgba()` 且注释说明。
2. **不要给普通卡片加品牌光阴影**（`--sh-ember`），它只属于"需要你点"的东西。
3. **不要 `transition: all`**，逐属性枚举，否则布局属性也会被带动。
4. **不要满屏动效**：环境光每屏一处，错开入场只用于首屏列表。
5. **必须保留 `prefers-reduced-motion` 降级**（三端都已加，别删）。
6. 深色面上的控件用**透明白描边**（`rgba(246,241,233,.16)`），不要用灰色填充。

## 六、已知取舍

- 两端 `tokens.css` / `base.css` 是拷贝而非共享包：两个独立 bundle，抽包要引入构建配置，
  当前规模不值得；代价是改配色要改两处（小程序第三处）。
- 小程序不引 UI 库，动效全部手写 wxss，`--sh-*` / `--ease-*` 用 rpx 与相同曲线。
- 后台图表是手写 SVG（7 根柱子不值得引 1MB 图表库），扩展成折线/双轴时再评估。

## 七、小程序菜品详情页（2026-11-26 下午重做）

结构：**大图 + 评分浮标 → 压在图上方的标题卡 → 评分卡（左分数右分布 + 推荐率）→ 评价卡 → 底部份数条**。

- 评分浮标放在图上是唯一能保证"图再暗也读得清"的做法：深色玻璃底（`rgba(20,17,14,.6)`）+
  1rpx 透明白描边，不用毛玻璃（小程序端兼容性不稳）。
- 标题卡 `margin-top: -64rpx` 压住图片并吃掉渐隐层，形成"纸压在照片上"的层次。
- 评分卡左侧大分数用衬线体 + 金色（`#b0741f`），和"朱橙=动作色"区分开：
  **金色只表示评价，橙色只表示可点**。
- 评价区不加卡片套卡片，一段一行，靠 `1rpx dashed` 分隔推荐率。
- 底部加份数步进器（1–99），合计随份数实时重算，按钮内联 `加入中` 防连点。

验证方式（重要）：微信开发者工具 CLI 报 `× initialize`（IDE 服务端口未开），无法自动截图。
改用**同源 WXSS 生成 1:1 HTML 预览**（rpx 按 750→375 折算）并用无头 Chrome 截图核对版式，
产物见 `docs/screenshots/miniprogram-dish-preview.png`。这是版式代理，不是模拟器实拍——
真机/模拟器仍需人工看一眼。

> 预览方法的一个坑：无头 Chrome 会把视口宽度钳到约 500px，`position: fixed` 按 500 排，
> 若再按 375 裁图，会误判成"底栏按钮溢出"。核对前先用 `getBoundingClientRect()` 量一遍。
