# 云膳外卖 YunShan

单人软件工程课程设计。纯本地模拟的在线外卖点餐平台：顾客小程序下单 → 模拟支付 → 商家接单派送 → 后台管理与审计，全链路无真实第三方依赖。

**当前状态**：W0–W8 全部完成，**119 个自动化测试全绿**，三端可完整演示，GitHub Actions CI 已接入。

## 技术栈（版本已锁定，勿改）

| 层 | 技术 | 版本 |
|---|---|---|
| 后端 | Spring Boot | 2.7.18 |
| 语言 | JDK | 1.8 |
| 持久层 | MyBatis-Plus | 3.5.3 |
| 数据库 | MySQL | 8.0（驱动 8.0.30） |
| 缓存 | Redis | 5.0.14 |
| 鉴权 | jjwt | 0.9.1 |
| 商家/后台前端 | Vue2 + 自建设计系统（无组件库） | 2.6.14 |
| 顾客端 | 微信小程序 | 基础库 2.30 |

## 端口分配

| 端口 | 用途 |
|---|---|
| 3306 | MySQL |
| 6379 | Redis |
| 8080 | 后端 Spring Boot |
| 8081 | 商家端 dev server |
| 8082 | 后台端 dev server |
| 80 | Nginx（/api 反代、/images 静态、/shop、/admin） |

## 功能范围

**顾客端（小程序，10 页）**
登录（验证码）→ 菜单（菜品 + 套餐混排）→ 菜品详情（规格/评分/评价）→ 套餐详情（内含清单/原价划线）→
购物车（改量/备注/套餐行区分）→ 提交订单 → 模拟支付 → 订单列表/详情 → **评价** → 地址管理（增删改/设默认）

**商家端（Vue2，5 页）**
订单处理（实时来单 WebSocket + 状态流转 + 详情抽屉）→ 菜品管理（CRUD/上下架/图片/口味）→
**套餐管理**（内含菜品选择器 + 实时省钱计算 + 价格校验）→ 经营统计（趋势/单品榜/**套餐榜**/分类占比）

**后台端（Vue2，6 页）**
总览（4 指标 + 7 天趋势 + 7 态分布 + 热销）→ 订单监控（8 格状态分布 + 详情）→
菜品审核 + **套餐审核**（只读）→ 账号权限（仅超管）→ **操作日志（含商家操作，按来源筛选）**

## 目录

```
yunshan-takeaway/
├── yunshan-backend/       # Spring Boot 单体后端（三端共用，135 个 Java 类 / 16 张表）
├── yunshan-miniprogram/   # 顾客端微信小程序（原生，无构建）
├── yunshan-shop-web/      # 商家端 Vue2
├── yunshan-admin-web/     # 后台端 Vue2
├── scripts/               # 启停脚本、数据复位
├── docs/                  # 转交文档、接口清单、设计系统、安全审计、截图
├── nginx/nginx.conf       # 80 端口统一入口
└── .ai-memory/            # 基线 / 交接 / 日志
```

## 本地启动

```bash
# 1. 基础设施（Redis + Nginx）
scripts\start-all.cmd

# 2. 建库建表 + 演示数据（每次跑完测试都要复位，测试会写库）
scripts\reset-demo-data.cmd
# 等价于：
# mysql -uroot -p123456 < yunshan-backend/src/main/resources/db/schema.sql
# mysql -uroot -p123456 yunshan < yunshan-backend/src/main/resources/db/demo_data.sql

# 3. 后端（JDK8 + Maven）
cd yunshan-backend
mvn spring-boot:run          # 8080

# 4. 全量测试（119 例，约 45 秒）
mvn test
```

## 商家端（Vue2 + 自建设计系统）

```bash
cd yunshan-shop-web
npm install --cache .npm-cache   # 首次
npm run serve                    # http://localhost:8081 ，/api 自动代理到 8080
```

登录：`shop01 / 123456`。

**设计系统**（`src/styles/tokens.css`）：暖纸底 `#faf7f2` + 朱橙 `#c8452b` 单点强调 + 中性墨色阶；
间距 4pt 基；动效只用 transform/opacity，指数缓动；支持 `prefers-reduced-motion`。

**断点**：≥1180 全侧栏 + 表格；1040–1179 收窄侧栏；≤1040 卡片布局；≤640 底部导航 + 全屏抽屉。

## 后台端（Vue2 · 自建设计系统）

```bash
cd yunshan-admin-web
npm install --cache .npm-cache   # 首次
npm run serve                    # http://localhost:8082 ，/api 自动代理到 8080
```

登录：`admin / 123456`。

## 顾客端小程序

微信开发者工具「导入项目」选 `yunshan-miniprogram`（原生，无构建）。

- 后端地址在 `utils/config.js`：`BASE_URL` / `IMAGE_BASE`，真机预览要改成局域网 IP
- `project.config.json` 已设 `urlCheck: false`；若仍被拦，在「详情 → 本地设置」勾「不校验合法域名」
- 演示账号：手机号 `13800138000`，验证码固定 `1234`

## 验收要点（答辩时最容易被追问的几条）

| 规则 | 为什么 |
|---|---|
| **营业额只算 2/3/4/5** | 待付款、已取消、已退款都不算；错了商家对账永远差一截 |
| **菜品榜只看单品，套餐单独成榜** | 两种颗粒度；混排后「米饭 3 份」和「双人套餐 2 份」没法比 |
| **榜单按 id 分组、不按名称** | 菜品改名后历史订单留旧名，按名称分组会把同一道菜拆成两行 |
| **套餐价 ≤ 内含菜品合计** | 比单点还贵是标错价，顾客一算就走 |
| **有在途订单的菜/套餐不许删** | 还在厨房里，删了小票对不上；只允许停售 |
| **订单列表用游标分页，不用 offset** | 订单是流水，offset 在翻页途中插入新单会导致重复或漏单 |
| **菜单 60 秒缓存 + 写操作主动失效** | 读多写少，但改完必须立刻看到 —— TTL 只是兜底 |
| **状态只走 CAS** | `UPDATE ... WHERE id=? AND status=?`，抢同一行的三方只有一方成功 |
| **一条明细只能是菜品或套餐** | `dishId` / `setmealId` 二选一，同时传或都不传都拒 |
| **评价四道闸** | 本人 / 已完成 / 单内菜 / 一单一次，唯一索引兜底 |
| **后台与商家日志共用表但分来源** | `admin.id=1` 是系统管理员，`employee.id=1` 是张店长，不标来源就是猜谜 |

## 文档

| 文档 | 内容 |
|---|---|
| [`docs/转交文档.md`](docs/转交文档.md) | **接手先看这个**：跑起来 / 业务规则动机 / 踩过的坑 / 完成度 |
| [`docs/api.md`](docs/api.md) | 接口清单（含口径说明与 curl 全链路） |
| [`docs/design-system.md`](docs/design-system.md) | 设计 token、动效参数、红线 |
| [`docs/security-review.md`](docs/security-review.md) | 安全审计（13 项，逐条处置结论） |

## 口径基线

所有实现以 `.ai-memory/baseline.md` 为准：7 态订单矩阵、15 张表、C1–C6 决策、红线落点。
文档与实现冲突时，以自动化测试（`mvn test`）为准。
