# 云膳外卖 YunShan

单人软件工程课程设计。纯本地模拟的在线外卖点餐平台：顾客小程序下单 → 模拟支付 → 商家接单派送 → 后台管理，全链路无真实第三方依赖。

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

## 目录

```
yunshan-takeaway/
├── yunshan-backend/       # Spring Boot 单体后端（三端共用）
├── yunshan-miniprogram/   # 顾客端微信小程序
├── yunshan-shop-web/      # 商家端 Vue2
├── yunshan-admin-web/     # 后台端 Vue2
├── scripts/               # 启停脚本、数据快照
├── docs/                  # 过程文档、接口集合、部署说明
├── nginx/nginx.conf       # 80 端口统一入口
└── .ai-memory/            # 基线 / 交接 / 日志
```

## 本地启动

```bash
# 1. 基础设施（D:\xxxxxxxxxxxxxxxxxx 下的脚本）
启动Redis.cmd
启动Nginx.cmd

# 2. 建库建表
mysql -uroot -p123456 < yunshan-backend/src/main/resources/db/schema.sql
mysql -uroot -p123456 yunshan < yunshan-backend/src/main/resources/db/demo_data.sql

# 3. 后端（JDK8 + Maven）
cd yunshan-backend
mvn spring-boot:run

# 4. 冒烟
mvn test
```

## 商家端（Vue2 + 自建设计系统）

```bash
cd yunshan-shop-web
npm install          # 首次；若沙箱限制缓存清理，加 --cache .npm-cache
npm run serve        # http://localhost:8081 ，/api 自动代理到 8080
```

登录账号：`shop01 / 123456`。页面按状态筛选，可接单、拒单（填原因）、派送、完成，10 秒自动刷新可关。

**设计系统**（`src/styles/tokens.css`）：暖纸底 `#faf7f2` + 朱橙 `#c8452b` 单点强调 + 中性墨色阶；间距 4pt 基；动效只用 transform/opacity，指数缓动；支持 `prefers-reduced-motion`。

**断点**：≥1180 全侧栏 + 表格；1040–1179 收窄侧栏 + 表格；≤1040 卡片式订单；≤640 隐藏侧栏改底部导航、抽屉全屏。

**打包体积**：vendors 144KB / app 38KB / css 36KB（gzip 后 51 + 11 + 7KB）。

## 后台端（Vue2 · 自建设计系统）

```bash
cd yunshan-admin-web
npm install --cache .npm-cache   # 首次
npm run serve        # http://localhost:8082 ，/api 自动代理到 8080
```

登录账号：`admin / 123456`。总览页给出今日订单、今日成交额、待接单、今日新增顾客，
配 7 态分布与近 7 日趋势；W4 再补订单监控、菜品、账号与日志。

## 转交 / 接手必读

新接手先看 **`docs/转交文档.md`**：五分钟跑起来、业务规则的动机、踩过的 14 个坑、当前完成度与下一步。

## 设计系统

见 `docs/design-system.md`：语义 token、圆角单源、4 级阴影、动效参数与红线。
改样式前先读这一页，不要在组件里写死色值。

## 接口文档

见 `docs/api.md`（20 个接口 + 可直接粘贴的 curl 全链路）。

## 顾客端小程序

用微信开发者工具「导入项目」选择 `yunshan-miniprogram` 目录即可（原生小程序，无构建）。

- 后端地址写死在 `utils/request.js`：`http://localhost:8080/api`
- `project.config.json` 已关掉域名校验；若仍被拦，在「详情 → 本地设置」勾「不校验合法域名」
- 演示账号：手机号 `13800138000`，验证码固定 `1234`
- 页面：登录 → 点餐（分类/加购）→ 购物车（改量/备注）→ 提交 → 立即支付 → 订单详情

## 口径基线

所有实现必须以 `.ai-memory/baseline.md` 为准：7 态订单矩阵、15 张表、C1–C6 决策、红线落点。文档与实现冲突时，以实现校验测试（`mvn test`）为准。
