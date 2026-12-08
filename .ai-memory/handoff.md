# 交接点（跨会话恢复进度用）

## 当前进度

- 阶段：**W8 完成**——技术债清偿（游标分页 + 菜单缓存）+ GitHub Actions CI
- 更新：2026-12-08
- 测试：**120 例全绿**（63 → 97 → 107 → 119 → 120）｜**CI 已绿**
- 后端 139 个 Java 类 / 16 张表；商家端 5 页；后台端 6 页；小程序 10 页

## ★★★ W8 技术债清偿（最新）★★★

### 1. 订单列表硬编码 LIMIT 200 → 游标分页

**问题**：`/api/user/order/list` 和 `/api/shop/order/list` 都是 `LIMIT 200`。
订单超 200 笔后老订单**静默消失** —— 不报错、日志干净，用户以为系统丢数据。

**改法**：
- `CursorPage<T>`（items/nextCursor/hasMore）+ `CursorUtils`（Base64URL 不透明游标）
- 游标含「时间 + id」双字段：同一毫秒可能有多笔单，只按时间会卡边界
- `status` 支持逗号分隔多值（`3,4`）——「进行中」需要同时查已接单与派送中
- 小程序改上拉加载；商家端取 50 条（看板不需要翻页）

**为什么不用 offset**：流水表翻页途中插入新单会导致重复或漏单。

### 2. 菜单 60 秒缓存 + 主动失效

**问题**：`menu()` 每次请求做五件事（查分类/菜品/评分聚合/口味分组/查套餐），
21 道菜无感，上百道会拖慢首屏。

**改法**：`CacheAsideReader`（通用 Redis 缓存 + 30 秒熔断降级，与 ShopConfigService
共用同一套熔断计时器 —— 抄两遍会让 Redis 抖动时故障表现不可预测）。
**关键是主动失效**：商家任何菜品/套餐写操作都调 `evictMenuCache()`，TTL 只是兜底。

### 3. GitHub Actions CI

`.github/workflows/ci.yml`：push 触发 → 起 MySQL 8 + Redis 5 容器 → 建库灌种子 → 跑 119 例。
只跑后端（前端靠人工看页面，快照测试会天天红）。

### W8 暴露的盲区（重点）

把 `LIMIT 200` 换掉后，**107 个已有测试一个都没红** ——
说明用户端和商家端的 `/order/list` 从来没被覆盖过。补了 6 例 `OrderCursorPageTest`。

补测试时连带发现两个问题：
1. `StatsRankAggregationTest` 依赖榜单 Top5 排名，被新测试造的数据挤出榜外
   → 改成补一笔大单确保进榜，并去掉「可能不在榜」的模糊断言。
2. 后台总览有 10 秒进程内缓存，测试下单后立刻读会拿到旧快照
   → 反射清私有字段，**不给生产代码加「清缓存」后门**。

### ★ CI 抓到的真 bug（这是 W8 最有价值的发现）

游标分页最初用「时间 + id」，本地 120 例全绿，CI **连挂两次**。

真根因：`orders.order_time` 是秒精度 `datetime`，JDBC 声明 `serverTimezone=Asia/Shanghai`。
CI 的 MySQL 容器跑在 **UTC**，写入/读出时区解释不一致 → 时间值漂移 →
`order_time = ?` 等值比较失效 → 同秒订单翻页重复。
**本地 MySQL 与 JVM 同为 +08:00，漂移为零，所以本地怎么跑都复现不出来。**

前两版修法都错了（截断到秒、改手写 SQL），第三版才想到时区。

最终：**游标只用自增 id**。单调性天然成立，一个 `id < cursorId` 就够，
不依赖精度与时区。将来换雪花 id 需重新确认单调性（已写进注释）。

教训：**「本地测试全绿」不等于「代码正确」**。CI 的价值不是「再跑一遍」，
而是跑在**不同环境**里，把只在特定条件下成立的假设暴露出来。

### W8 端到端验证（13 项全过）

```
游标分页结构 / 第一页 3 条 / 有 nextCursor / 第二页无重复
status=3,4 只返回 3 或 4 / 脏游标 400
菜单缓存 4771 字节 / 新增菜品后缓存变 0 / 顾客菜单立刻含新菜
商家端分页结构正常
```

### Redis 停机时的行为（已验证）

113 例在 Redis 停机状态下全绿 —— 熔断降级有效，接口只慢一次。
`MenuCacheTest` 在 Redis 不可用时自动 skip（`Assumptions`），不伪装通过。

## ★★ W7 全量体检修复（历史）★★

这一轮不是加功能，是**系统性地找上一轮留下的错**。逐条都是实测确认的，不是猜。

### 修掉的真实缺陷

**1. 排行榜按名称分组 → 同一道菜改名后拆成两行**（最严重）
`ShopStatsMapper.topDishes` / `AdminStatsMapper.topDishes` 原来是
`GROUP BY d.dish_id, d.name`。而 `order_detail.name` 是**下单快照**（改名后历史订单保留旧名，
这是刻意的）。于是同一道菜在榜上会拆成：
```
红烧肉       2 份
旧名红烧肉   3 份     ← 同一 dish_id，谁都不足以冲上第一
```
实测复现过：临时插一条旧名明细，两个 SQL 分别返回 2 行 / 1 行。
**修复**：只按 `dish_id` 分组，显示名 `IFNULL(MAX(dd.name), MAX(d.name))` 取当前菜名
（LEFT JOIN dish，逻辑删除的菜回落成历史快照名）。套餐榜同理。
新增 `StatsRankAggregationTest` 3 例锁住，并**故意还原旧 SQL 验证测试会红**。

**2. `OrderStatus.nameOf(int)` 对 null 会 NPE**
7 处调用直接传实体的 `Integer status`。DB 保证非 null 所以之前没炸，但
「取一个状态名」失败绝不该把接口打成 500。改成 `nameOf(Integer)`，null 返回「未知状态(空)」。

**3. 验证码固定 1234 + 永不过期 + 可重放 = 知道手机号就能登进别人账户**
（security-review.md 的 S3，原标注「需你决策」，本轮直接落地）
改：取码后 **5 分钟有效 + 用后失效**，同码不能重放。
通过 `yunshan.sms.require-issue` 控制：生产/演示 `true`（强制先取码），
dev/测试 `false`（18 处集成测试登录不受拖累）。
新增 `MockSmsComponentTest` 7 例（未取码拒 / 单次消费 / 错码不消费 / 过期拒 / 按号隔离 / null 安全 / 放宽画像）。
**实测严格模式**：未取码 → 「请先获取验证码再登录」；取码后 → 成功；同码重放 → 拒绝。

**4. 购物车减到 0 静默删行**
`updateNumber` 对 `<=0` 就是删除，但顾客不知道这个约定，手滑少点一下东西就没了。
加二次确认弹窗。

### 清掉的死代码
- `MenuCategoryVO.ofSetmeals()` —— 从未被调用
- `SetmealQueryService.setmealCategoryIds()` —— 从未被调用（连带 CategoryMapper 依赖、4 个 import）
- `DishManageService` / `SetmealManageService` 的 `ACTIVE_STATUS` 常量 —— 两处都未使用
- `OperationLogService.recordShop()` 的三参重载 —— 未使用
- `ShopAuditAspect.paramsOf()` 的 `result` 参数 —— 完全没用到

### 验证
- 119 例全绿；两端 `npm run build` 通过；小程序 JS 语法 0 错误
- **30 项端到端检查**（`/tmp/e2e.py`）：三端登录/隔离、菜单双数组、套餐详情、加购合并、
  下单支付、接单派送完成、评价写入/去重/未完成拒绝、金额篡改拦截、统计口径、审计来源
  → 30 passed / 0 failed
- 无 SQL 注入（`.last()` 全部是常量或 `static final int`）

### 用 WorkBuddy 资料库核对过设计基线
找到原始 6 篇设计文档中还在 `/tmp` 的 3 篇（`test.md` / `项目启动方案.md` / **`方案评审与优化版 V1.1`**），
逐条核对：
- 15 张表 → 我们 16 张（15 + 后加的 `dish_review`）✅
- 7 态状态机矩阵 → 与 `OrderStatus` 完全一致 ✅
- `utf8mb4` → 我们实际是 `utf8mb4_0900_ai_ci`（MySQL 8 默认，比要求的 general_ci 更新）✅
- 最小可演示闭环（1 菜品/1 单/模拟支付/接单/完成）→ 早已超出 ✅




## ★★ W6 新增（历史）★★

**商家侧审计**：`operation_log` 加 `source`（admin/shop）+ `idx_log_source_id`。
后台 #1「系统管理员」与商家 #1「张店长」靠 source 分得清。
`ShopAuditAspect` 用 AOP 统一拦 `com.yunshan.shop.controller` 的 POST/PUT/DELETE，
新增写接口自动进日志；登录除外、GET 不记、失败也记 `result=0`。
姓名按 source 去 admin/employee 各自表取快照；关键字搜索**包含 params**（否则日志写了也搜不到）。
后台日志页加来源分段 + 操作人来源标签。`ShopAuditLogTest` 5 例。

**W6 踩的坑**：日志写对了但搜不到 —— `OperationLogMapper` 的 keyword 原来只匹配
operation/admin_name，审计最常搜的菜名只在 params 里。补上 params 匹配才真的可用。

**端到端验证过**：商家建菜/改状态/删除 → 后台按 source=shop 查到 3 条，全是「张店长 #1」；
source=admin 查到「系统管理员 #1」；搜菜名命中 params。

**现在仍未做**：
1. 小程序真机走查（这台机器只有 `AppData\Local\微信开发者工具\User Data`，没主程序和 CLI）
2. 套餐口味、评价图片

---

## ★ W5 交接要点（历史，已完成）

**新增了什么**
1. 套餐完整链路：`Setmeal`/`SetmealDish` entity + mapper、`SetmealManageService`（商家端）、
   `SetmealQueryService`（顾客端）、`ShopSetmealController`、`UserSetmealController`、`AdminSetmealController`（只读）。
2. 购物车与下单支持套餐：`CartAddDTO`/`OrderItemDTO` 加 `setmealId`，`CartService` 分两条合并键，
   `UserOrderService` 拆 `buildDishDetail` / `buildSetmealDetail`。
3. 统计：`ShopStatsVO.topSetmeals` + `ShopStatsMapper.setmealTop` + `DishStatsMapper.setmealSoldCounts`
   / `setmealActiveOrderCounts`；**并修掉了 topDishes 混排套餐的老缺陷**（两条 SQL 加 `dish_id IS NOT NULL`）。
4. 评价：`ReviewService.write`、`POST /api/user/order/{id}/review`、`dish_review.order_id` + 唯一索引。
5. 前端：商家端 `SetmealManage.vue` + 侧栏入口 + 统计页套餐榜；小程序 `pages/setmeal`、`pages/review`、
   菜单页双数组渲染、购物车行类型区分、订单详情评价入口；后台 `AdminDishes.vue` 加套餐只读块。

**三个必须知道的坑**
1. `dish_review` 改了表结构（加 `order_id` + `uk_review_order_dish`），**必须重建库**，
   否则 `mvn test` 报 Unknown column。复位脚本：`scripts\reset-demo-data.cmd`。
2. 种子里的「双人套餐」原本标 ¥72 但单品合计只有 ¥64（比单点贵）—— W5 的价格校验抓出来并改成 ¥56。
   `AdminSetmealReviewTest` 现在断言所有套餐优惠额 ≥ 0。
3. 小程序 `wx:for` 嵌套时内层覆盖外层 `index`，评价页星级必须显式 `wx:for-index`。

**验证过的端到端链路**（curl 级，非模拟器）
顾客登录 → 菜单（菜品+套餐）→ 加购套餐 → 下单 ¥62（套餐 34 + 单品 28）→ 支付 →
商家接单/派送/完成 → 后台只读看套餐 → 统计（营业额 ¥106 含套餐，菜品榜无套餐，套餐榜 2 条）→
订单详情 reviewable=true → 评价宫保鸡丁 5 星 → 均分 4.7→4.8 → 重复评价被拒 → reviewed=true。

**下一步建议（W5 当时的，前两项已完成，见上面的 W6 段）**
1. ~~小程序真机走查~~ —— 仍未做，见 W6 段。
2. ~~商家侧审计~~ —— W6 已完成。
3. 评价图片（`dish_review` 没有 image 列）。


## 设计基线 v2（2026-11-26 下午重做，改样式前先读 `docs/design-system.md`）

- 语言：shadcn/ui 定骨架 + transitions.dev 管动效 + Rare UI 每页一处点睛（已装技能 `ui-design-languages`、`web-design-layout`）。
- Token 唯一来源 `yunshan-shop-web/src/styles/tokens.css`（语义层/圆角单源/4 级阴影/动效 token/字号阶），不要在组件里写死色值。
- `yunshan-admin-web/src/styles/{tokens,base}.css` 是上面两份的**拷贝**（两套独立 bundle，没做共享包）；改配色时两处一起改，或者先抽共享包再改。
- 语汇：暖纸 `#faf7f2`、朱橙 `#c8452b`（只用于"需要动作"的地方）、墨色阶 `--ink-*`。
- 动效：只动 `transform`/`opacity`；进入 `--ease-out-expo`，离开 `--ease-in-quad`；已支持 `prefers-reduced-motion`。
- 断点：1180（侧栏收窄 + 图表堆叠）、1040（表格→卡片）、640（侧栏隐藏 + 底部导航 + 全屏抽屉 + 指标 2 列）。
- v2 骨架：**深色控制带 + 暖纸内容区**。商家端放待接单大数字，后台端放 4 个指标（发丝线分隔），小程序放门店卡。
- 光晕（Rare UI 点睛）：每屏一处 `radial-gradient + blur + glow-drift 20s`，必须能被 reduced-motion 冻住。
- 订单行左侧脊线颜色随状态变化，是"一眼看出待处理"的核心视觉，别删。

## 已完成

### W0（基线）
1. 环境体检 12/12 全绿（JDK8 / Maven3.8.8 / MySQL8.0.46 / Redis / Nginx80 / Node / Git / 端口）。
2. monorepo 骨架 + git 基线；依赖版本锁死（无 latest/*）。
3. 契约：Result / ErrorCode / OrderStatus(7 态矩阵) / BusinessException / 全局异常 / MoneyUtils / MaskUtils / JwtTokenProvider。
4. 15 张表 + 演示数据（21 菜品、三分支订单、账号 123456）。

### W1 后端（2026-11-25 完成）
5. 数据层：10 个 entity + mapper；`OrderMapper` 内置 CAS 方法（paySuccess / cancelUnpaid / accept / rejectAndRefund / deliver / complete / selectTimeoutUnpaidIds）。
6. mock 三组件：`MockPayComponent`（失败率读 `shop_config.pay.mock.fail.rate`）、`MockSmsComponent`（固定 1234）、`MockLocationComponent`。
7. 接口：`/api/user/{auth,dish,cart,order}`、`/api/shop/{auth,order}` 共 18 个端点，清单见 `docs/api.md`。
8. 鉴权：`AuthInterceptor` 按路径前缀判 audience，三端独立密钥，串端 401。
9. 定时任务：`OrderTimeoutTask` 每 60s 扫超时未支付订单（BR-01），逐单 try/catch。
10. 测试：21 个用例全绿；并发 20 轮实测「支付胜 2 / 取消胜 18」，异常数据 0 条。

### W1 商家端页面（2026-11-26 完成）
11. `yunshan-shop-web`：vue-cli5 + Vue2.6.14 + Element UI 2.15.14；`vue.config.js` dev 8081 + `/api` 代理 8080。
12. `api/request.js`：自动带 Bearer、`code!==200` 统一 Message 提示、401 清 token 回登录页。
13. `views/Login.vue`：账号密码登录（演示账号已预填 shop01/123456），token 存 localStorage。
14. `views/OrderList.vue`：五个状态 tab、接单/拒单（填原因）/派送/完成、详情弹窗含明细、8s 轮询可开关。
15. 验证：`npm run build` 通过（app 13KB / vendors 915KB）；dev server 起在 8081，页面 HTML 正常、`/api` 代理登录返回「张店长」、待接单列表返回 1 笔；浏览器实拍页面已渲染出表格与状态标签。

### W1 商家端设计重构（2026-11-26 中午）
16. 设计系统落地：`styles/tokens.css` + `styles/base.css`（reset、按钮、输入、焦点、滚动条、减弱动效）。
17. 组件：AppShell（侧栏/折叠/底部导航）、KpiCard（数字滚动 + 强调态）、StatusPill（7 态）、OrderDrawer（时间线 + 明细）、ReasonDialog、ToastHost（自建 toast，不再依赖组件库）。
18. 页面：Login 左右分栏品牌页（900 以下收单栏并补小品牌标）；OrderList 加 KPI 概览、带计数的状态筛选、本地搜索、骨架屏、空状态、行进场动效。
19. 交互：10s 自动刷新（隐藏页签暂停）、按钮内联 loading、ESC 关抽屉、拒绝原因必填。
20. 性能：移除 Element UI 全量引入；vendors 915KB → 144KB，gzip 51KB；构建通过。
21. 修掉的问题：窄屏表单横向溢出（grid 缺 minmax(0,1fr)）、780px 误判为手机（断点 860→640）、表头与行内边距错位 3px、抽屉占满整宽。

### W1 顾客端小程序（2026-11-26 下午完成）
22. 原生小程序（基础库 2.30，无构建），五页：login / menu / cart / orders / order，tabBar 用原生三项（点餐/购物车/订单，无图片依赖）。
23. `utils/request.js` 统一 Result 处理、401 清 token 回登录页、错误透传后端原文；`utils/api.js` 收口 12 个接口调用。
24. 后端补齐：`GET /api/user/address/list|default`、`POST /api/user/cart/number`；下单支持不传地址落默认地址。
25. 修复 Redis 停机拖慢主链路：`ShopConfigService` 加 30 秒熔断 + Redis 超时 300ms；并发测试 86s → 2.1s，21 用例在 Redis 停机时全绿。
26. 验证：按小程序调用顺序 curl 走通（登录→菜单→加购→改量→地址→提交→支付→详情，含"不传地址"分支）；JSON 与 JS 语法全部校验通过。未做真机/模拟器运行（开发者工具 CLI 端口未开启）。

### 小程序模拟器实测修正（2026-11-26 下午）
27. 在微信开发者工具里实跑发现并修掉两个布局问题：
    - 分类横滑栏 `scroll-view` 高度塌陷，被下方菜品卡压住 → 显式 `height: 100rpx` + `align-items: center`。
    - 购物车地址卡右侧「默认」标签溢出卡片 → `.addr/.addr-main` 加 `overflow: hidden`，`.addr-line1` 允许换行。
28. 补 tabBar 图标：原先无图标时底栏是灰色纯文字；用 PIL 生成 81×81 双色 PNG（点餐/购物车/订单各两态）放 `images/`，`backgroundColor` 改纸色 `#faf7f2`。
29. 待真机确认：模拟器里 tabBar 底色仍显示为灰（配置已写死纸色），怀疑是模拟器渲染，真机再验。

### 菜品图片 + 评价 + 安全加固（2026-11-26 傍晚）
30. 图片：AI 生成 21 道菜 + 1 张套餐图，裁掉水印、统一转 720×720 JPEG(q82)，平均 105KB，存 `uploads/dish/`；后端加 `/images/**` 静态映射（缓存 1 天）。
31. 第 16 张表 `dish_review`（N-D06）：23 条种子评价；`GET /api/user/dish/{id}` 与 `/reviews`；菜单 `DishVO` 带 rating/reviewCount，评分汇总一次 GROUP BY 避免 N+1。
32. 小程序改版：菜单卡改为"图片 + 名称 + 描述 + 星级 + 价格 + 加号"，新增 `pages/dish/dish` 详情页（大图 / 评分分布 / 评论列表 / 加入购物车），购物车改真实缩略图。
33. 安全：DB 口令与 JWT 密钥改环境变量；验证码 60s/次+5次/时、登录 10 次/分、商家登录 8 次/分；订单列表 LIMIT 200。
34. 性能：Redis 熔断 30s；商家端轮询加签名比对跳过重渲染；图片压缩。
35. 审计报告 `docs/security-review.md`（13 项，已修 7 项，其余为建议/待决策）。

### 设计系统 v2（2026-11-26 下午）
42. 装了 `UI 设计语言库`（shadcn / transitions.dev / beUI / Rare UI / Beautiful UI 路由）与 `网站设计与排版美化` 两个技能，按路由表取 shadcn + transitions + rareui 三套。
43. tokens v2：语义层（bg/fg/card/muted/primary/border/ring/chart-1..5）、圆角单源 `--radius` 派生、阴影 4 级 + 品牌光、transitions.dev 全套动效 token、字号阶；旧名 `--dur-*`/`--ease-out-quart` 保留映射，老组件零改动。
44. 商家端：侧栏改深色（带底部微光），页头换成深色控制带（待接单大数字 + 实时徽标），KPI 从 4 张减到 3 张并加悬停抬起，筛选改分段控件（白色药丸浮起）。
45. 后台端：页头换成深色数据带，4 个指标用发丝线分隔（不再用卡片），柱图逐根生长，状态行/热销榜错开入场，0 值状态整行降噪。
46. 小程序：全局补 `--sh-1/2`、`--sh-ember`、`--dur-*`、`--ease-*`、`--r-xl` 与 `rise-in`/`glow-drift`；门店卡加暖光漂移，分类选中改朱橙渐变，菜品卡加静态阴影，加号按压缩放。
47. 修一个真 bug：小程序 `--ink-800` 未定义（只在 Web 端有），`dish.wxss`/`order.wxss` 里两处文字色其实是失效的，已补 `--ink-800/--ink-600`。
48. 修窄屏缺陷：后台数据带堆叠后左侧发丝分隔线变成"L 形挂线"，1180 以下全部撤掉。

### W2-④ 来单 WebSocket 推送（2026-11-27 中午）→ W2 收尾
71. 后端 `websocket` 包：`ShopNotifyHandler`（握手校验 shop 令牌 / ping-pong / 广播串行写）+ `WebSocketConfig`（`/ws/shop`）+ `OrderNotifier`（业务只依赖这一层）。
72. 推送点在 `UserOrderService.pay` 成功后，且用 `TransactionSynchronization#afterCommit`：事务回滚的订单不会误推。
73. 推送失败只记日志，不影响支付；`broadcast` 对同一 session 加锁，避免并发写抛 IllegalStateException。
74. 商家端 `api/socket.js`：令牌走 query、指数退避重连（1→15s 封顶）、25s 心跳、页签隐藏暂停。
75. OrderList：收到 new-order → toast + 刷列表 + 控制带闪 900ms；**在线时不轮询**，断线才回落 10s；控制带与页脚都显示通道状态。
76. `vue.config.js` 加 `/ws` 代理（必须 `ws: true`），否则 dev server 把升级请求当普通 HTTP。
77. 测试：`OrderNotifyTest` 2 例（真起端口、真握手、真支付触发推送 / 无效令牌被 4001 关闭），全量 41 例全绿。

### W2-③ 收货地址增删改（2026-11-27 中午）
64. 后端 `AddressService` 重写：create / update / delete / setDefault，全部 `@Transactional`；核心不变量是"每个用户最多一个默认地址"，每次写完 `ensureDefault` 兜底。
65. 规则：第一条自动成默认、上限 20 条、删默认自动补位、手机号 `^1[3-9]\d{9}$`、越权 403 且无副作用。
66. 接口：`POST /api/user/address`、`PUT /{id}`、`DELETE /{id}`、`POST /{id}/default`（此前只有 list/default）。
67. 小程序新增两页：`pages/address/address`（列表 + 选择模式 + 设默认/编辑/删除）、`pages/address/edit`（region picker + 标签 chip + 默认开关）。
68. 购物车地址卡改为可点：进地址页选择模式，选中后通过 `getCurrentPages()` 回传上一页；无地址时显示虚线"添加收货地址"入口。
69. 顺手修：校验异常提示去掉英文字段名（原来会回「phone 手机号格式不正确」）。
70. 测试：`AddressCrudTest` 6 例（首条默认 / 覆盖默认 / 编辑 / 删默认补位 / 字段校验 / 越权），全量 39 例全绿。

### W2-② 顾客取消订单 + 限流可配置（2026-11-27 中午）
60. 后端 `POST /api/user/order/{id}/cancel`：只允许本人、只允许 `1 待付款 → 6`，走既有 CAS `cancelUnpaid`；已支付明确提示走商家退款。
61. 小程序订单详情：待付款态底部加「取消订单」（描边次要按钮），二次确认后调用，失败复原按钮。
62. 修配置债：限流阈值原来硬编码在三个 Controller 里，改成 `yunshan.rate-limit.*` 配置项；
    `application-dev.yml` 放宽（测试同分钟重复登录会被自己的限流拦住），生产值不变。
63. 测试：`OrderCancelTest` 3 例（取消成功 / 重复与已支付拒绝 / 越权 403 且无副作用），全量 33 例全绿。

### W2-① 菜品口味（2026-11-27 中午）
54. 后端：`DishFlavor` entity/mapper + `FlavorService`（读分组、批量查 hasFlavor、校验并规范化口味串）。
55. 接口：详情返回 `flavors`（name/values/required），菜单返回 `hasFlavor`；`cart/add` 与 `order/submit` 的 `flavor` 全部服务端校验。
56. 规则：值必须属于该菜可选集、同组只能选一项；**不传口味放行**（口味是偏好不是交易规则，硬拦会卡死历史购物车）。
57. 小程序：详情页新增「选规格」卡（chip 单选、必选组拦截并提示）；菜单对有规格的菜把「＋」换成「选规格」并跳详情；购物车提交补上被丢掉的 `flavor`（原来丢了会导致下单校验失败）。
58. 修复：`cart.js` 提交 payload 只传 dishId/number，口味丢失 —— 这是本轮发现的真 bug。
59. 测试：`DishFlavorTest` 4 例（分组下发 / 合并键 / 非法值 / 落库），全量 30 例全绿。

### 小程序菜品详情页重做（2026-11-26 下午）
49. 结构：大图 + 评分浮标（深色玻璃底）→ 压图上方的标题卡 → 评分卡（左大分数/右分布条 + 推荐率）→ 评价卡 → 底部份数条。
50. 新增交互：份数步进器 1–99（合计实时重算）、按钮内联「加入中」防连点、失败恢复按钮、下架态与首屏骨架。
51. 推荐率 = 4 星及以上占比（真实派生值，不编数据）。
52. 配色分工固定：**金色只表示评价，朱橙只表示可点**。
53. 验证：JSON/JS/WXSS 变量审计全过；因 devtools CLI 无法启动，用同源 WXSS 生成 1:1 HTML 预览核对版式（`docs/screenshots/miniprogram-dish-preview.png`），**不是模拟器实拍**。

### W1 后台端（2026-11-26 中午完成，W1 收官）
36. 后端：`Admin` entity / `AdminMapper` / `AdminAuthService` / `POST /api/admin/auth/login`（BCrypt + audience=admin + 记录 `last_login_time` + 5 次/分限流）。
37. 后端：`GET /api/admin/overview` 只读聚合——4 个 KPI + 7 态分布（按 1→7 固定输出、缺项补 0）+ 近 7 日趋势（补零）+ 热销 Top5；进程内 10 秒缓存。
38. `LoginVO` 增加 `role` 字段（后台端用，另两端传 null 由 Jackson 省略），统一三端登录返回体。
39. 前端 `yunshan-admin-web`：vue-cli5 + Vue2.6，复用同一套 tokens/base（拷贝，非 npm 包）；登录页（黑底品牌区 + 表单）+ 总览页（KPI 四联 / 手写 SVG 柱图 / 7 态条形 / 热销榜）；侧栏标注 W4 的项点击只给提示。
40. 未引 element-ui 与 echarts：vendors 143.89KB（gzip 50.74KB）、app 23.31KB、css 23.10KB。
41. 测试：新增 `AdminAuthTest` 5 例（登录成功/错误口令/空字段/越权/总览结构），全量 **26 例全绿**。

### W3 商家侧（2026-11-27 下午）
78. 菜品管理：`DishManageService`（列表/详情/增改/上下架/删除）+ `ShopDishController`；口味全量替换，`flavors` 不传则不动。
79. 删除规则：有进行中订单（1/2/3/4）拒删并指路停售；删除时清购物车，避免永远下不了单的脏行。
80. 分类管理：`CategoryService`，同类型不许重名、分类下有菜不许删（不做级联删）。
81. 图片上传：`ShopUploadController` 扩展名白名单 + `image/*` + 5MB + UUID 重命名 + `uploads/dish/yyyyMM/`。
82. 商家主动退款：`POST /api/shop/order/{id}/refund`，2/3/4 → 7，与拒单共用业务结果，前端复用 `ReasonDialog`。
83. 经营统计：`ShopStatsMapper` + `ShopStatsService` + `GET /api/shop/stats/overview`，口径只算 2/3/4/5，趋势按天补零。
84. 前端：菜品管理页（深色控制带 + 分段分类 + 表格/卡片双布局 + 右侧编辑抽屉）、经营统计页（14 天柱图 + 排行 + 分类占比）。
85. 种子数据：补 12 笔近 13 天历史订单 + 1 笔退款单，让统计页与后台趋势有形状。
86. 测试：`DishManageTest` 7 例 + `ShopStatsRefundTest` 2 例，全量 **50 例全绿**。

### W4-A 后台账号与操作日志（2026-11-27 下午）
87. `OperationLog` entity/mapper + `OperationLogService`：写日志吞异常、参数脱敏（password/pwd/token → ***，截断 500）、姓名存快照。
88. `RequestTimingInterceptor` 记录请求开始时间，日志据此写 `cost_ms`（登录 70~150ms，主要是 BCrypt）。
89. `AdminAccountService`：CRUD + 启停 + 重置密码；三条防呆「不能停用自己 / 不能给自己降级 / 不能删自己」，另有「至少留一个启用的超管」兜底。
90. `/api/admin/account/**` 整组仅 role=1；运营进不来（403），但能看操作日志。
91. 日志写入点：后台登录成功/失败、账号新增/编辑/启停/改密/删除。
92. 前端：账号权限页（表格 + 编辑弹窗 + 改密弹窗 + 角色选择）、操作日志页（模块分段 + 搜索 + 分页 + 失败行浅红）。
93. 登录时把 admin id 存进 `localStorage.yunshan_admin_id`（"我"的标记与"不能停用自己"都靠它）。
94. 测试：`AdminAccountAndLogTest` 6 例（CRUD 不含密码 / 三防呆 / 运营 403 / 校验 / 日志脱敏 / 跨端 401），全量 **56 例全绿**。

### W4-B 后台订单监控（2026-11-27 下午）
95. `AdminOrderQueryMapper` 手写分页 SQL（`ORDER BY order_time DESC, id DESC`，不按 id）+ `AdminOrderService` + `AdminOrderController`，全只读。
96. 列表带 `statusCounts`：7 态固定输出、缺项补 0，且不受筛选影响（分布条反映全局）。
97. 详情返回订单 + 中文状态 + 明细，前端不再维护状态字典。
98. 前端订单监控页：深色带 + 8 格状态分布（可点筛选）+ 表格 + 详情抽屉（收货信息 / 明细 / 时间线）。
99. 设计取舍：后台不提供代商家退款 —— 多一个入口就多一条绕过状态机的路径。
100. 测试：`AdminOrderMonitorTest` 4 例（分页结构+7 态+倒序 / 筛选 / 详情 404 / 跨端 401），全量 **60 例全绿**。

### W4-C 后台菜品审核（2026-11-27 下午）→ W4 收官
101. `AdminDishController`：`GET /api/admin/dish/list` 复用 `DishManageService.list`，只读。
102. 分类选项单独给 `GET /api/admin/dish/categories`：三端受众隔离，后台令牌打 `/api/shop/**` 一律 401。
103. **没有写接口**：菜品写权限归商家端独占（N-D04），测试断言 `POST /api/admin/dish` 返回 405/404。
104. 前端菜品审核页：深色带 + 分类分段 + 只读表格（缩略图/分类/价格/规格/销量/状态 + 在途徽标）。
105. 修：admin-web 的 dev 代理缺 `/images`，缩略图全是裂图（alt 文本显示成菜名）。
106. 测试：`AdminDishReviewTest` 3 例（列表字段 / 筛选 / 只读+隔离），全量 **63 例全绿**。

## 下一步（W4 之后）

W2 四项全部 done：口味、取消、地址、WebSocket 来单。

1. **W4 已完成**（订单监控 / 菜品审核 / 账号权限 / 操作日志）。
2. **套餐管理**：`setmeal` / `setmeal_dish` 表都在，商家端还没入口；小程序侧也没有套餐展示。
3. **收尾项**：小程序模拟器真机走查（devtools CLI 报 initialize，需手动开工具）、顾客评价入口（已完成订单打分写 `dish_review`）。

0. **视觉走查遗留**：小程序三页（菜单 / 详情 / 购物车）只做了代码级校验 + HTML 版式预览，
   未在模拟器实拍——微信开发者工具 CLI 报 "initialize" 失败（IDE 服务端口未开），需手动打开工具看一遍。

1. **菜品口味选择**：`dish_flavor` 表已就绪，菜单接口带上口味选项，小程序详情页给单选/多选，下单时随明细落库。
2. **地址增删改**：目前只有 list/default，缺新增与编辑（小程序结算页"换地址"要能改）。
3. **订单取消**：顾客侧 `1→6` 主动取消（现在只有超时任务会取消）。
4. **来单 WebSocket 提醒**：后端已有 `websocket` 包占位与 nginx `/ws/` 反代，商家端接上实时新单提醒。
5. **后台端 W4**：订单监控、菜品管理、账号权限、操作日志（侧栏已占位）。
6. **演示前**：`scripts\reset-demo-data.cmd` 复位；小程序用微信开发者工具「导入项目」选 `yunshan-miniprogram`，勾「不校验合法域名」。

## 常用命令

```bash
# 后端
export JAVA_HOME=D:/xxxxxxxxxxxxxxxxxx/jdk8
export PATH=$JAVA_HOME/bin:D:/xxxxxxxxxxxxxxxxxx/apache-maven-3.8.8/bin:$PATH
cd D:/xxxxxxxxxxxxxxxxxx/yunshan-takeaway/yunshan-backend
mvn spring-boot:run          # 8080
mvn test                     # 26 用例

# 商家端（另开一个终端）
cd D:/xxxxxxxxxxxxxxxxxx/yunshan-takeaway/yunshan-shop-web
npm run serve                # 8081，自动代理 /api → 8080
npm run build                # 产物在 dist/

# 后台端（另开一个终端）
cd D:/xxxxxxxxxxxxxxxxxx/yunshan-takeaway/yunshan-admin-web
npm run serve                # 8082，admin/123456
npm run build

# 演示库复位（测试会污染数据）
scripts\reset-demo-data.cmd
```

## 已知坑

- 系统级 `JAVA_HOME` 指向已删除的 `E:\3333\jdk17`，靠用户级变量生效；用 `终端-JDK8.cmd` 最稳。
- Redis / Nginx 手动启动（`scripts\start-all.cmd`），机器重启后必须重拉。
- Nginx 必须用项目 conf 启动（`-p nginx/ -c nginx/nginx.conf`），否则 `/api` 反代与 `/images` 不生效；`nginx/temp`、`nginx/logs` 目录缺了会 emerg 退出。
- `orders.idempotency_key`、`payment_record.order_id`、`payment_record.pay_no` 均为唯一索引；空串会互相冲突，代码里已把空串转 null。
- 并发支付时第二个线程可能因 RR 快照读不到已提交流水而抛"支付失败"，属预期（前端表现=重试即可），测试只断言不产生第二条流水。
- 沙箱禁 `sc.exe` / `reg.exe` / `WMIC.exe`，查服务用 `netstat` / `tasklist`。

---

# W9（2026-12-08）· 小程序三层走查

## 一句话

待办 1（真机走查）从「卡在扫码」推到「三层全绿」：
**数据链路 49 项 + 模拟器实拍 22 项 + 下单闭环 25 项，全部 PASS。**

## 关键突破：扫码这一关怎么过

之前卡了两周的根因不是配置，是**微信开发者工具没登录**：
`islogin: false` 时 `cli.bat open` 报 `code 10 需要重新登录`，
`cli.bat auto` 报 `APPID_ERROR`。扫码是硬门槛，只能人来做。

通了之后链路是：

```bash
cli.bat login --port 40785 --qr-format image --qr-output D:\\xxx\\wx_qr.png  # 人扫
cli.bat auto --project ...\yunshan-miniprogram --auto-port 9421            # 开自动化
cd .mp-auto && npm install miniprogram-automator --cache ../.npm-cache     # 一次性
node tools/mp_live_walk.js && node tools/mp_order_flow.js                  # 跑
```

## 三个待确认项的答案（转接文档坑 #12 可以划掉）

1. **tabBar 底色**：实拍是 `#faf7f2` 米白，**不是默认灰**。
2. **rpx 换算**：289×625 视口下排版正常，圆角/间距/字号层级都对。
3. **图片域名白名单**：`urlCheck: false` 生效，后端图片全部显示。

## 6 个「不读页面代码就写测试」的翻车（都值得记）

| 想当然 | 实际 |
|---|---|
| 下单传 `{addressId, remark}` | 要 `{addressBookId, items:[...], amount, idempotencyKey, clearCart}` |
| 订单列表一定有 `nextCursor` | `hasMore=false` 时字段整个不存在（Jackson non_null） |
| 订单详情是扁平 `{status, amount, items}` | 是 `{order, details, statusText}` 嵌套 |
| `page.screenshot()` | 0.13.0 在 `mp.screenshot()`，Page 上没有 |
| 详情 data 有 `flavors` | 是 `flavorGroups`（dish.js 做的映射） |
| 跳转后还能 `page.callMethod('load')` | 实例已失效，要 `mp.reLaunch` 重挂载 |

**通用教训：断言必须从页面代码抄，不能从「一般应该长这样」推。
这跟 W8 那条「本地全绿不等于代码正确」是同一件事的两面。**

## 环境层的两个坑

1. **别给 git 配全局代理**。W9 中途配了 `http.https://github.com.proxy=127.0.0.1:7897`
   （Clash Verge），当时好用；Clash 一退出，git 立刻 `Could not connect to server`，
   比原来的抖动更糟。正确做法是按次用：
   `git -c http.curloptResolve="github.com:443:140.82.114.4" push`
2. **二维码文件扩展名是假的**。`--qr-output xxx.png` 写出来是 JPEG，
   读图工具报格式不符，改后缀 `.jpg`。
3. **CLI 起的 IDE 窗口不可见且全黑**。`visible=False`，`ShowWindow` 能拉出来
   但渲染仍黑（GPU），用 `--disable-gpu` 起，或只走自动化端口不看界面。

## 没验的（模拟器不等于真机）

真机 DPR 字体观感、`scroll-view` 手势惯性、低端机滚动性能、
iPhone 安全区适配（`env(safe-area-inset-bottom)`）、真机域名校验。

## 数字

- 新增工具 3 个：`mp_e2e_probe.py`（49 项）、`mp_live_walk.js`（22 项）、
  `mp_order_flow.js`（25 项）
- 新增真模拟器截图 18 张（`mp-live-*` 11 张 + `mp-flow-*` 7 张）
- 后端 120 例仍全绿，CI 绿

---

# W10（2026-12-08）· 订单号同秒碰撞（CI 抓到的第二个环境差 bug）

## 怎么发现的

W9 把文档推上去后，CI 在 `bac3af5` **挂了一次**：

```
DishReviewWriteTest.multipleItemsAndDefaultContent:188
  -> completeOrder:355 -> submitOrder:348
  JSON path "$.code" expected:<200> but was:<600>
```

600 是「订单提交失败，请重试」。**本地 122 例全绿，怎么跑都不出。**

同一个提交 `26f42af` 重跑 CI 又绿了 —— 典型的概率性 bug。
这正是 W8 那条教训的复现：**本地全绿 ≠ 代码正确**。

## 根因（不在评价逻辑，在订单号）

```java
// 修前
return "YS" + now.format("yyyyMMddHHmmss") + String.format("%04d", random.nextInt(10000));
```

同一秒只有 **10000 种取值**。CI 机器快、用例密集，
日志里**一秒钟下了 59 单** —— 按生日问题算，碰撞是必然。
本地跑得慢，一秒几单，撞不上。

第二个问题更致命：catch 块**只按 idempotencyKey 回读**。
撞号时幂等键是新的，回读必然为空，于是：

```java
throw new BusinessException(ERROR, "订单提交失败，请重试");  // ← 真实原因被藏起来
```

用户看到的是「请重试」，日志里看不到「订单号重复」。这个信息损失让排查多花了一轮。

## 修法三处

1. **随机数 4 位 → 6 位**：同秒取值 1 万 → 100 万（降两个数量级，不是保证）
2. **区分冲突来源**：先按幂等键回读，命中走幂等返回；否则认定撞号，换号重试最多 3 次
3. **撞号打 warn 带原号和新号**，不再静默吞成通用错误

```java
private InsertResult insertOrderWithNumberRetry(Order order, String idemKey, Long userId) {
    for (int attempt = 0; attempt <= NUMBER_RETRY; attempt++) {
        try {
            orderMapper.insert(order);
            return new InsertResult(order, false);
        } catch (DuplicateKeyException e) {
            Order existing = findByIdempotencyKey(idemKey);
            if (existing != null) { ... return new InsertResult(existing, true); }
            if (attempt < NUMBER_RETRY) { order.setNumber(generateOrderNumber()); continue; }
            throw new BusinessException(...);
        }
    }
}
```

## 新增测试（这是原有盲区，之前零覆盖）

`OrderNumberUniqueTest` 两例：

1. **16 线程并发 320 单** —— 修前稳定 3 单失败，修后全通过。
   注意第一版写的是「串行下 200 单」，本地要跑 6 秒，一秒内只落几单，**撞不上**。
   必须并发才能压进同一秒。
2. **同幂等键连提 4 次** —— 返回原单，明细只有 1 条（防重构改坏幂等路径）。

## 数字

- 全量 **122 例绿**（原 120 + 新增 2）
- CI 三次连续绿：`fe30daa` / `26f42af` / `7436efc`
- 之前那个「本地永远复现不了」的坑，现在有了本地可复现的回归测试

## 教训（和 W8 那条并列）

> **概率性 bug 必须用并发的测试才能抓住。**
> 串行跑 200 次看着很努力，实际把压力摊到了 6 秒里，
> 每秒钟只剩几单 —— 恰好躲开了要测的那个条件。
> 「测试跑得多」不等于「测到了」，跟「本地全绿不等于代码正确」是同一件事。
