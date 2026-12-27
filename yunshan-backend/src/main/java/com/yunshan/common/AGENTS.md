# AGENTS.md · 公共设施包规约（common）

> 上游规约：[`../../../AGENTS.md`](../../../AGENTS.md) · [`../../yunshan-backend/AGENTS.md`](../../AGENTS.md)
>
> 本包 16 个文件、1102 行，是**所有业务模块的底座**。
> 这里改一行，三端 189 个接口可能一起变。所以改动前必须读完本文。

---

## 一、逐目录索引

```
common/
├── aspect/       ShopAuditAspect.java        商家写操作审计（183 行）
├── cache/        CacheAsideReader.java       Redis 缓存 + 30s 熔断（103 行）
├── config/       WebMvcConfig.java           拦截器注册、CORS、静态资源（69 行）
├── constant/     OrderStatus.java            7 态矩阵 + 文案（101 行）
├── exception/    BusinessException.java     业务异常（32 行）
│                 GlobalExceptionHandler.java 全局异常处理（50 行）
├── interceptor/  AuthInterceptor.java        JWT 三端受众隔离（109 行）
│                 RequestTimingInterceptor.java 耗时日志（25 行）
├── result/       ErrorCode.java              错误码枚举（33 行）
│                 Result.java                统一响应包装（87 行）
├── security/     RateLimiter.java            滑动窗口限流（69 行）
├── util/         CursorUtils.java            游标分页（75 行）
│                 MaskUtils.java              手机号脱敏（44 行）
│                 MoneyUtils.java             BigDecimal 金额工具（57 行）
└── vo/           CursorPage.java             游标页包装（43 行）
                  LoginVO.java               登录响应（22 行）
```

### 各设施的「唯一入口」纪律

| 需求 | 必须走 | 不许 |
|---|---|---|
| 读缓存 | `CacheAsideReader.get()` | 自己调 `redisTemplate.opsForValue()` |
| 金额运算 | `MoneyUtils.add/multiply/sameAmount` | `double`、手写 `setScale` |
| 分页 | `CursorUtils` + `CursorPage` | `LIMIT offset, size` |
| 当前用户 | `@RequestAttribute(AuthInterceptor.ATTR_USER_ID)` | 从 `HttpServletRequest` 抠 |
| 业务错误 | `new BusinessException(ErrorCode.X, "具体原因")` | 直接返回 `Result.error(500, ...)` |
| 限流 | `RateLimiter.allow(key, limit, windowMs)` | 自己维护 `ConcurrentHashMap` 计数 |

**为什么反复强调「唯一入口」**：这些设施内部都有隐性状态
（熔断计时器、游标上限、脱敏规则）。抄一份出去，状态就分叉，
表现为「有的接口降级了、有的没有」「有的地方脱敏了、有的没有」，极难查。

---

## 二、六条硬约束

### 1. `AuthInterceptor` 的三端受众隔离

```
/api/user/**   → Audience.USER
/api/shop/**   → Audience.SHOP
/api/admin/**  → Audience.ADMIN
```

`resolveAudience(uri)` 按前缀判定，跨端令牌一律 401。
**新增接口时第一件事就是确认路径前缀**，前缀错了等于把接口暴露给了别的端。

身份通过 `request.setAttribute(ATTR_USER_ID, ...)` 传递，
Controller 用 `@RequestAttribute` 取，Service 不碰 HttpServletRequest。

### 2. `GlobalExceptionHandler` 把错误包成 HTTP 200 + body.code

这是本项目最反直觉、也最容易写错测试的一条：
**所有业务异常都返回 HTTP 200**，真实错误码在响应体 `code` 字段里。

| Code | 含义 |
|---|---|
| 200 | 成功 |
| 400 | 参数错误 |
| 401 | 未登录 / token 失效 |
| 403 | 越权 |
| 404 | 不存在 |
| 600 | 业务规则拒绝 |

**测试断言方式**：断言「没有写入口」时要同时接受
`HTTP 405/404` 和 `body.code != 200` 两种形态，
只断言 HTTP 状态码会假绿。这条在 `marketing/AGENTS.md` 里也写了。

错误信息三条要求：说清是什么、说清该怎么办、不泄露内部细节
（不把 SQL 异常、堆栈、表名抛给前端）。

### 3. `Result` 与 Jackson `non_null`

全局配置 `non_null`，**null 字段整个不出现**，不是给 `null`。
前端判空必须用 `(obj && obj.field) || 默认值`，
不能用 `!== null`（`undefined !== null` 永远为 true）。

### 4. `CacheAsideReader` 的 30 秒熔断

Redis 连续失败后暂停访问，避免每个请求都等超时（实测 2 秒级）。
熔断计时器与 `ShopConfigService` 共用一份 —— 这是刻意的，
避免两套独立熔断状态。主动失效走 `evict(key)`，不要等 TTL。

### 5. `OrderStatus` 是 7 态的唯一定义

1 待付款 / 2 待接单 / 3 已接单 / 4 派送中 / 5 已完成 / 6 已取消 / 7 已退款。
状态迁移一律走 CAS（`UPDATE ... WHERE status=期望态`），
不要在这里加「状态机引擎」—— 判定散落到 SQL 的 CASE WHEN 会让规则分叉。

### 6. `ShopAuditAspect` 只审计商家端写操作

切点按 `@PostMapping`/`@PutMapping`/`@DeleteMapping` 在
`com.yunshan.shop.controller` 下匹配，**新 Controller 放这个包下就自动覆盖**。
读操作不审计（会把表灌满、审计价值递减），这是 W6 的决定。
审计带 `source` 列区分后台/商家来源。

---

## 三、改动影响面自查

改 `common/` 下任何文件前，先回答：

- [ ] 这个改动会不会让三端某个接口的响应形状变了？（尤其 `Result` / `GlobalExceptionHandler`）
- [ ] 有没有别处「抄了一份」同样的逻辑，需要一起改？（grep 一下）
- [ ] 熔断 / 限流 / 游标上限这类隐性状态，有没有变成两份？
- [ ] 涉及 `OrderStatus` 的话，7 态矩阵与 CAS 迁移点都要过一遍
- [ ] 跑 `mvn -o test`（262 例）+ `python tools/check_api_contract.py`

---

*本文件由 W15 建立。*
