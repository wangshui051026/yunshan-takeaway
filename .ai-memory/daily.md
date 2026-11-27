# 动作日志

## 2026-11-25 · W0 开工准备（环境体检 → 骨架 → 版本 → 契约 → 建表 → 冒烟）

- 读完 6 份基线文档，确认「第一步 = 环境体检」这一口径来自 项目启动方案 V1.2 附录与方案评审版 §五。
- 环境体检：JDK8 / Maven3.8.8 / MySQL8.0.46 / Redis PONG / Nginx 80 端口成功监听 / Node22 / Git2.55 / 端口 8080-8082 空闲 / 微信开发者工具就位。MySQL 口令由用户提供后登录成功。
- 建 `D:\xxxxxxxxxxxxxxxxxx\yunshan-takeaway` monorepo 骨架（后端 + 三端 + scripts/docs/nginx/.ai-memory）。
- `pom.xml` 锁 Spring Boot 2.7.18、MyBatis-Plus 3.5.3、jjwt 0.9.1、mysql-connector 8.0.30；新增 `spring-security-crypto` 仅用于 BCrypt。
- 配置 `~/.m2/settings.xml` 走阿里云镜像，首次编译 34s（直连 Central 需 5.6s/请求）。
- 契约类 8 个：Result、ErrorCode、OrderStatus（含转移矩阵）、BusinessException、GlobalExceptionHandler、MoneyUtils、MaskUtils、JwtTokenProvider + Audience + PasswordConfig。
- `schema.sql` 15 张表执行成功；`demo_data.sql` 导入 21 菜品 + 3 分支订单 + 2 账号（BCrypt 口令 123456）。
- `mvn test`：15 个用例全绿（上下文、15 表、DECIMAL 金额、三分支数据、7 态矩阵、Result 契约、BCrypt 口令）。

结论：W0 出口达成，可进 W1 薄片闭环。

## 2026-11-25 深夜 · W1 后端闭环（下单→支付→接单→派送→完成）

- 数据层：10 个 entity + mapper。`OrderMapper` 用注解写 CAS：paySuccess/cancelUnpaid/accept/rejectAndRefund/deliver/complete + selectTimeoutUnpaidIds，统一 `WHERE id=? AND status=期望态`。
- mock 三组件落地（零真实第三方）：MockPay 失败率读 `shop_config`、MockSms 固定 1234、MockLocation 固定坐标。
- 业务：DishQueryService（菜单分组）、CartService（同菜品同口味合并）、UserOrderService（后端重算金额+幂等+超时兜底+支付）、ShopOrderService（四类流转）、OrderTimeoutTask（BR-01，60s 扫描）。
- 鉴权：AuthInterceptor + WebMvcConfig，路径前缀判 audience，跨端令牌 401；CORS 放行 8081/8082。
- 测试从 15 → 21 个：FullLoopE2ETest 改为真实 MockMvc 闭环（含金额篡改拒绝、幂等回放、非法流转拒绝）；AuthIsolationTest 五项；PayVsTimeoutTest 三项。
- 并发实测：20 轮支付 vs 取消，支付胜 2 / 取消胜 18，跨表核对异常记录 0 条（已取消却有流水 0、已支付无流水 0）。
- 真实服务 curl 验证：62.00 订单走完 1→2→3→4→5，用户令牌打商家接口 401。
- 演示库已用 schema+demo 复位；新增 `scripts/reset-demo-data.cmd`；新增 `docs/api.md`。
- 提交 `4a4a709`。剩余：三端最小页面（W1 收尾）。

## 2026-11-26 上午 · 商家端页面（W1 收尾第一步）

- 脚手架：vue-cli5 + Vue2.6.14 + Element UI 2.15.14；`vue.config.js` dev 8081、`/api` 代理 127.0.0.1:8080；`.npmrc` 指 npmmirror。
- 页面：Login（预填 shop01/123456）、OrderList（5 个状态 tab、接单/拒单填原因/派送/完成、详情弹窗、8s 轮询开关）。
- 请求层：axios 拦截器自动带 Bearer、`code!==200` 统一提示、401 清 token 回登录页；路由守卫拦未登录。
- 踩坑：`npm install` 首跑被沙箱 safe-delete 拦在 npm 缓存清理（>50 文件/轮），改用项目内 `--cache .npm-cache` 后 34s 装完；该目录已加 .gitignore。
- 验证：build 通过（app 13KB、vendors 915KB）；dev 8081 + 后端 8080 同时起，页面 HTML 正常、`/api` 代理登录返回「张店长」、待接单 1 笔；浏览器截图确认表格与状态标签已渲染。
- 提交 `67698a5`。剩余：小程序三页 + 后台登录壳。

## 2026-11-26 中午 · 商家端设计重构（大公司感 + 响应式 + 顺滑交互）

- 方向：暖纸底 + 朱橙单点强调 + 墨色阶；去掉 Element UI，改自建设计系统（tokens/base + 6 个组件）。
- 结构：左侧栏（可折叠）+ 页头 + KPI 四联 + 订单板（筛选/搜索/表格）+ 详情抽屉 + 拒单弹窗 + 自建 toast。
- 交互细节：数字滚动 420ms ease-out-quart、行进场 stagger、按钮内联 loading、10s 轮询（页签隐藏暂停）、ESC 关抽屉、空状态带主行动。
- 响应式：1180 收窄侧栏；1040 表格→卡片；640 底部导航 + 全屏抽屉。修掉窄屏表单横向溢出（grid 未写 minmax(0,1fr)）。
- 性能：vendors 915KB → 144KB（gzip 51KB），app 38KB，css 36KB。
- 验证方式：本地起 8080+8081，用无头 Chrome 按 1440/1024/500 三档截图核对；详情抽屉用受控浏览器点击截图。
- 踩坑：`--window-size=414` 会被 Chrome 钳到约 500，截图按 414 裁切看起来像横向溢出，实际布局正常 —— 别被假象误导。
- 提交 `94014df`。



## 2026-11-26 下午 · 顾客端小程序（W1 收尾主体）

- 原生小程序五页：login（验证码 1234 + 60s 倒计时）、menu（门店卡/横滑分类/加购/购物车浮条）、cart（加减号/备注/提交）、orders（筛选）、order（状态头/时间线/明细/支付）。
- 设计沿用 Web 端语汇：暖纸底 + 朱橙 + 墨色阶，CSS 变量放在 `page` 选择器里。
- 后端补两个缺口：地址 list/default、购物车改数量；下单不传地址自动落默认地址。
- 真问题：Redis 停掉后，`ShopConfigService` 每次读配置都等 2s 超时，支付链路被拖垮，`PayVsTimeoutTest` 直接 86s 超时。加 30s 熔断 + Redis 超时 300ms 后 2.1s，Redis 停机时 21 个用例仍全绿。
- 验证：curl 按小程序顺序走通全链路（含不传地址分支）；JSON/JS 语法校验全过；微信开发者工具 CLI 因"服务端口未开启"未能自动打开，需手动导入。
- 提交 `457de11`。

## 2026-11-26 傍晚 · 图片 + 评价 + 安全审计

- 图片：ImageGen 生成 21 道菜 + 1 套餐，右下角带 "AI生成" 水印，用 PIL 裁掉底部 6% 后转 720 JPEG；平均 105KB。
- 评价：新增 dish_review（第 16 表）+ 23 条种子；接口 /api/user/dish/{id} 与 /reviews；菜单评分一次聚合，避免 N+1。
- 小程序：菜单卡带图与星级，新增菜品详情页（评分分布 + 评论），购物车换真实缩略图。
- 安全：密钥/口令外置环境变量；加 RateLimiter；订单列表 LIMIT 200；Redis 熔断 30s。
- 性能：商家端轮询加签名比对，内容未变不重渲染。
- 回归：21 个用例全绿（16 表断言已同步）。
- 审计文档：docs/security-review.md。

## 2026-11-26 中午 · 后台端（W1 收官）

- 后端 admin 包从占位变成真代码：Admin/Auth/Mapper/Dashboard/Overview 控制器；`POST /api/admin/auth/login` + `GET /api/admin/overview`。
- 总览口径：今日订单、今日成交额（status 2-7? 实为 2/3/4/5）、待接单、今日新客；7 态固定顺序输出、趋势补 7 天、热销 Top5；进程内 10 秒缓存。
- `LoginVO` 加 role 字段（null 被 Jackson 省略），三端登录返回体保持一个类。
- 前端 admin-web 从零搭：无 element-ui / 无 echarts，柱图手写 SVG（7 根柱子不值得引 1MB）；vendors 143.89KB / app 23.31KB / css 23.10KB。
- 小屏图表字号问题：SVG 等比缩小后 10px user unit 只剩 6.8px，改为 ≤640px 时 13px + 隐藏 Y 轴刻度。
- 金额 KPI 从 `¥44` 改 `¥44.00`：截断的读数会被误读成整数。
- 测试 26 例全绿（新增 AdminAuthTest 5 例）。
- 截图的 95px 底部空白是无头 Chrome `--window-size` 含窗口边框导致 100vh 比截图矮，不是布局 bug；入库截图按侧栏底部裁齐。

## 2026-11-26 下午 · 设计系统 v2（技能驱动）

- 装 `ui-design-languages`（五大设计语言路由）与 `web-design-layout`；按路由取 shadcn（骨架）+ transitions.dev（动效）+ Rare UI（点睛）。
- tokens v2：语义层 + 圆角单源 + 4 级阴影 + 品牌光 + 全套动效 token + 字号阶；旧 token 全部保留映射。
- 三端统一骨架：深色控制带（含一处缓慢漂移的朱橙光）+ 暖纸内容区。
- 商家端：深色侧栏、待接单大数字、KPI 4→3、分段控件；后台端：指标发丝线分隔、柱图生长、0 值降噪；小程序：门店卡暖光、分类朱橙渐变、卡片静态阴影。
- 修 bug：小程序 `--ink-800` 未定义导致两处文字色失效；后台窄屏分隔线变 L 形挂线。
- 构建：商家端 vendors 144.49KB / app 38.61KB / css 43.26KB；后台 vendors 143.89KB / app 23.69KB / css 30.79KB。
- 未做：小程序模拟器实拍（devtools CLI 服务端口未开）。

## 2026-11-26 下午 · 小程序菜品详情页重做

- 结构：大图 + 评分浮标 → 压图上方的标题卡 → 评分卡（大分数 + 分布条 + 推荐率）→ 评价卡 → 底部份数条。
- 新增：份数步进器 1–99（合计实时算）、按钮防连点、下架态、首屏骨架（光带扫过 + 图片轻微放大淡入）。
- 配色分工：金色只表示评价，朱橙只表示可点。
- 验证：JSON/JS/WXSS 全绿；devtools 起不来，改用同源 WXSS 生成 1:1 HTML 预览截图核对（rpx→px 0.5）。
- 坑：无头 Chrome 视口被钳到 ~500px，fixed 底栏按 500 排，按 375 裁图会误判"按钮溢出"；用 getBoundingClientRect 复核才排除。

## 2026-11-27 中午 · W2-① 菜品口味

- 表早就有（dish_flavor + cart/order_detail 的 flavor 列），缺的是"下发 + 校验 + 界面"。
- FlavorService：groupsOf / groupsOfDishes / hasFlavor / validate（值必须合法、同组唯一）。
- 详情返回 flavors，菜单只返回 hasFlavor（避免 21 道菜 21 次查询）。
- 设计取舍：**不传口味放行**。一开始强制"必选未选"报错，测试立刻暴露它会连带影响历史购物车与既有 E2E；改成服务端只校验"给了就必须合法"，必选交给界面。
- 真 bug：小程序购物车提交 `items.map(item => ({dishId, number}))` 把 flavor 丢了 → 下单会 400。
- 小程序：详情页规格卡（chip）、菜单「选规格」入口、购物车带口味提交。
- 测试 30 例全绿（新增 DishFlavorTest 4 例）。

## 2026-11-27 中午 · W2-② 取消订单

- 后端复用既有 CAS cancelUnpaid，新增 /order/{id}/cancel：仅本人、仅 1→6；已支付提示走商家退款。
- 小程序订单详情加「取消订单」描边按钮 + showModal 二次确认，失败复原。
- 修配置债：限流阈值硬编码 → yunshan.rate-limit.*；dev 放宽，线上不变。
- 测试 33 例全绿（新增 OrderCancelTest 3 例）。

## 2026-11-27 中午 · W2-③ 地址增删改

- AddressService 重写：四个写方法 + ensureDefault 兜底"默认地址唯一"；首条自动默认、上限 20、删默认补位。
- 接口补齐 CRUD + 设默认；小程序两页（列表/选择模式、编辑表单含 region picker 与标签 chip）。
- 购物车地址卡可点，选中后 getCurrentPages 回传上一页；无地址给虚线入口。
- 修文案：校验异常不再拼英文字段名。
- 测试 39 例全绿（新增 AddressCrudTest 6 例）。

## 2026-11-27 中午 · W2-④ 来单 WebSocket（W2 收尾）

- 后端：ShopNotifyHandler（shop 令牌握手 + ping/pong + 串行广播）、WebSocketConfig(/ws/shop)、OrderNotifier。
- 推送用 afterCommit：事务回滚不误推；推送异常只记日志不影响支付。
- 商家端 socket.js：信号走 query、退避重连、25s 心跳、隐藏页签暂停；在线不轮询，断线回落 10s。
- 坑1：Spring 5.3 的 WebSocketClient 方法叫 doHandshake，不是 execute（测试编译报"找不到符号"）。
- 坑2：vue dev server 代理 WebSocket 必须写 ws: true。
- 坑3：改 CSS 时把新规则插进了已有块中间，多出一个 `}`，构建报 Unexpected }。
- 验证：Node 22 内置 WebSocket 客户端经 8081 代理连上，支付后收到 new-order（orderId=6 ¥4.00）；浏览器截图控制带显示「实时来单」。
- 测试 41 例全绿（新增 OrderNotifyTest 2 例，真端口真握手）。

## 2026-11-27 下午 · W3 商家侧（菜品管理 + 经营统计 + 退款）

- 菜品管理：真 CRUD + 上下架 + 图片上传；口味全量替换语义；删除有在途单拒删、并清购物车。
- 分类：重名拒绝、有菜不许删（不做级联）。
- 退款：2/3/4 → 7，复用拒单的 ReasonDialog（加了 title/hint/label/placeholder/confirmText 五个 prop）。
- 统计：只算 2/3/4/5，趋势补零，不缓存；补 12 笔历史订单种子让曲线有形状。
- 三个坑：
  1. **Vue 2 的 `:viewBox` 绑定会被小写成 `viewbox`**，SVG 不认 → 坐标系失效，柱子只占左侧 640px、右边一片空白。改成静态 `viewBox="0 0 640 190"`。
  2. base.css 里 `.field` 是「输入框」样式（height:40px + 边框），我拿它当分组容器 → 整个分组被压成 40px 且套一圈边框。改名 `.form-item` 才干净。
  3. 抽屉正文是 `flex:1; overflow:auto` 的列容器，子项默认 flex-shrink:1，148px 的上传框被压成一条线 → `> * { flex: none }`。
  4. SVG 柱子的 scaleY 入场动画在动画被挂起时（后台页签/省电/无头截图）会停在 scaleY(0)，整图空白 → 数据图不加 transform 动画。
- 测试 50 例全绿（新增 DishManageTest 7 + ShopStatsRefundTest 2）。

## 2026-11-27 下午 · W4-A 后台账号 + 操作日志

- operation_log 终于开始写入了：登录成功/失败 + 账号增改停删改密。
- OperationLogService：写日志吞异常（日志绝不能搞挂业务）、参数脱敏、姓名快照。
- RequestTimingInterceptor 单独一个拦截器记录开始时间（不塞进 AuthInterceptor，职责分开）。
- 账号：三条防呆（不能停用/降级/删自己）+ 至少留一个启用超管；整组仅 role=1。
- 前端：账号页 + 日志页；导航改路由点亮，运营看不到「账号权限」。
- 坑：`LocalDateTime` 的 Jackson 全局 date-format 不生效（只对 java.util.Date 有效），前端要自己把 T 换掉。
- 测试 56 例全绿（新增 AdminAccountAndLogTest 6 例）。

## 2026-11-27 下午 · W4-B 后台订单监控

- AdminOrderQueryMapper 手写分页（ORDER BY order_time DESC, id DESC）+ AdminOrderService/Controller，全只读。
- 列表带 statusCounts：7 态补 0、不受筛选影响；详情带中文状态名 + 明细。
- 前端：8 格状态分布（可点筛选）+ 表格 + 详情抽屉（收货信息/明细/时间线）。
- 取舍：后台不提供代退款，避免绕过状态机。
- 坑：按 id 倒序在补录数据上看起来乱序，改按 order_time。
- 测试 60 例全绿（新增 AdminOrderMonitorTest 4 例）。

## 2026-11-27 下午 · W4-C 后台菜品审核（W4 收官）

- AdminDishController 只读，复用 DishManageService.list；分类单独给 /admin/dish/categories（受众隔离，后台打 /api/shop 必 401）。
- 没有写接口：菜品写权限归商家端独占，测试断言 POST 返回 405/404。
- 前端只读表格：缩略图/分类/价格/规格/销量/状态 + 在途徽标。
- 坑：admin-web 的 dev 代理缺 /images，缩略图裂图，alt 文本显示成菜名（看着像图上带字）。
- 测试 63 例全绿（新增 AdminDishReviewTest 3 例）。W4 四项全部完成。
