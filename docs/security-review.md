# 云膳 · 安全与性能审计（2026-11-26）

范围：`yunshan-backend`（Spring Boot 2.7 + MyBatis-Plus）、`yunshan-shop-web`（Vue2）、`yunshan-miniprogram`（原生小程序）。
方法：逐文件人工审阅 + 针对性实测（限流、越权、并发、图片体积、Redis 故障注入）。

## 一、结论速览

| 级别 | 数量 | 已修复 | 需你决策/接受风险 |
|---|---|---|---|
| 高 | 1 | 1 | 0 |
| 中 | 5 | 4 | 1（验证码策略） |
| 低 | 7 | 2 | 5（建议项） |

没有发现可被直接利用的注入、越权或越界读写；主要风险集中在**凭证管理**和**演示期认证强度**。

## 二、安全问题

### S1【高·已修】数据库口令与 JWT 密钥硬编码在仓库
`application-dev.yml` 里 `root/123456`、`application.yml` 里三把 JWT 密钥都是明文提交的。
**影响**：仓库一旦外传，等于把数据库和三端令牌签发权一起交出去。
**修复**：改为环境变量覆盖，保留开发默认值便于本地跑：
```yaml
username: ${YUNSHAN_DB_USER:root}
password: ${YUNSHAN_DB_PASSWORD:123456}
user-secret: ${YUNSHAN_JWT_USER_SECRET:...}
```
**仍需你做**：真实部署时 `export YUNSHAN_DB_PASSWORD=... YUNSHAN_JWT_USER_SECRET=...`，并把 `.env` 加进 `.gitignore`。

### S2【中·已修】验证码与登录接口无频率限制
原来 `/api/user/auth/sms-code` 可无限调用（本地模拟虽不发短信，但接口语义是发送），登录也无尝试上限。
**修复**：`RateLimiter`（单机内存滑动窗口）——验证码同号 60 秒 1 次、每小时 5 次；顾客登录同号每分钟 10 次；商家登录同账号每分钟 8 次。超限返回 600 + 明确文案。
**局限**：内存实现，多实例部署要换 Redis 版本（接口不变）。

### S3【中·需你决策】验证码固定 1234，登录仅凭手机号
这是演示设计，但意味着**任何人只要知道手机号就能登录成该用户**。
**建议**：课程演示可保留，但在答辩时主动说明"生产需接真实短信 + 验证码 5 分钟过期 + 一次性消费 + 图形验证码"。若要现在就改，我可以加"验证码 5 分钟过期 + 用后失效"，约 30 分钟。

### S4【中·已修】订单列表无上限
`GET /api/user/order/list` 和商家端列表原来直接 `SELECT *`，订单累积后可被一次性拉全表。
**修复**：服务端 `LIMIT 200`；前端轮询加了签名比对（见 P2），不再无意义重渲染。分页留到 W3。

### S5【中·已修】Redis 故障时"降级"实际很慢
缓存挂了以后每次读配置都等 2 秒连接超时，支付链路被拖垮——实测并发测试从 86 秒才恢复。
**修复**：30 秒熔断窗口 + 超时降到 300ms，故障时 2.1 秒跑完同一组测试。

### S6【低·已核验】SQL 注入
全部使用 MyBatis-Plus 条件构造器；唯一的自定义 `@Select` / `@Update` 也都用 `#{}` 占位，无字符串拼接。`limit` 之类无参数拼接的 SQL 只出现在常量位置。

### S7【低·已核验】越权访问
- 订单：`assertOwner` 校验 userId，读写前必查。
- 地址：`AddressService.requireUsable` 校验归属，下单不传地址时落默认地址。
- 购物车：改数量/删除都校验 userId。
- 三端令牌：`AuthInterceptor` 按路径判 audience，`AuthIsolationTest` 5 个用例覆盖串端、伪造、篡改。

### S8【低·已核验】异常信息外泄
`GlobalExceptionHandler` 统一收敛：业务异常只回 message，未知异常回"服务器内部错误"并只把堆栈写日志。

### S9【低·建议】传输与依赖
- 未启用 HTTPS（本地演示可接受）。上线必须配证书，否则 JWT 在明文链路上可被截获。
- 无 CSRF 风险：鉴权走 Authorization 头而非 Cookie，不存在浏览器自动携带。
- 依赖已锁版本，但没有 CVE 扫描；建议加 `dependency-check-maven` 到 CI。

## 三、性能问题

### P1【中·已修】菜单评分若逐条查会 N+1
菜品 21 道、评价表 23 条时无感，但评价增长后每道菜一次聚合查询会变成 21 次往返。
**修复**：`DishReviewMapper.selectRatingSummary()` 一次 `GROUP BY dish_id` 拿全量汇总，`DishQueryService` 内存合并。

### P2【中·已修】商家端每 10 秒整表重渲染
`setInterval` 拉全量订单后直接 `this.orders = data`，Vue 会为每行做 diff + 触发 `transition-group` move。
**修复**：先算 `id:status:amount` 签名，与上次一致就跳过赋值；服务端另加 `LIMIT 200`。

### P3【中·已修】Redis 超时拖慢主链路
见 S5，同一处修复。

### P4【中·已修】菜品图片过大
AI 生成的 1024×1024 PNG 单张 1–2MB，21 张走小程序会明显卡顿（首屏要等图）。
**修复**：统一转 720×720 JPEG（quality 82、progressive），**平均 105KB**，总计 2.3MB；`/images/**` 由 Spring 静态资源直接吐出并带 `Cache-Control: max-age=86400`。小程序侧用 `lazy-load`。

### P5【低·建议】菜单可加短缓存
`menu()` 每次两次查表 + 一次聚合。数据量小可接受；若要优化，在 `ShopConfigService` 同款"Redis + 熔断降级"策略下缓存 60 秒即可。

### P6【低·建议】分页
订单列表目前上限 200、前端一次全取。订单上千后应改游标分页（`order_time < ?`），并给 `(status, order_time)` 复合索引（已有 `idx_orders_status`）。

### P7【低·建议】图片存储
当前存在本地 `uploads/`，由后端静态服务。数据量上来后建议交给 Nginx `alias`（项目里 `nginx/nginx.conf` 已写好 `/images` 段），后端不参与文件 IO。

## 四、本轮为支持"图片 + 评价"所做的架构改动

| 项 | 说明 |
|---|---|
| 表 | 新增第 16 张表 `dish_review`（dish_id / user_id / nickname / rating / content / create_time），已写入 `schema.sql` 与 `demo_data.sql`（23 条种子评价） |
| 接口 | 新增 `GET /api/user/dish/{id}`（含评分）、`GET /api/user/dish/{id}/reviews`（汇总 + 列表） |
| 菜单 | `MenuCategoryVO.dishes` 由 `Dish` 改为 `DishVO`，带 `rating` / `reviewCount` |
| 静态资源 | `/images/**` → `${yunshan.image.upload-dir}`，只读，支持缓存头 |
| 基线 | 15 张表 → 16 张表，需要同步更新《开工基线确认单》与 `baseline.md`（已改） |

> 决策记录 N-D06：评价功能需要独立存储，故补建 `dish_review`；不影响既有 15 张表的关系与状态机。
