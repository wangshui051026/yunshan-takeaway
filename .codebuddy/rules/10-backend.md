---
description: 后端 Java 改动规则 —— 分层、事务、SQL、异常、缓存
globs:
  - "yunshan-backend/**/*.java"
alwaysApply: false
---

# 后端规则

> 完整版：[`yunshan-backend/AGENTS.md`](../../yunshan-backend/AGENTS.md)
> 评审清单：[`review/checklists/backend.md`](../../review/checklists/backend.md)

## 分层

| 层 | 只做 | 不做 |
|---|---|---|
| Controller | 接参 → 调 Service → 包 Result | 业务分支、SQL、事务 |
| Service | 业务规则、事务边界 | 碰 `HttpServletRequest` |
| Mapper | SQL | 业务判断（`CASE WHEN` 决定分支） |

当前用户从 `LoginContext.requireUserId()` 取，不从 request 取——
这样 Service 能被定时任务和测试直接调用。

## 命名

| 后缀 | 含义 |
|---|---|
| `XxxManageService` | 写操作，规则重、有事务 |
| `XxxQueryService` | 读操作，可加缓存 |
| `XxxService` | 读写混合或轻量 |

新增业务域照 `SetmealManageService` 的路子：
entity → mapper → ManageService → QueryService → Controller → api.md → **测试**。

## 事务

```java
@Transactional(rollbackFor = Exception.class)   // rollbackFor 不能省
```

默认只回滚 `RuntimeException`，抛 `Exception` 时会静默提交。

**事务里不能做：**

| 禁止 | 替代 |
|---|---|
| 发 WebSocket | `TransactionSynchronization.afterCommit` |
| 调外部 HTTP | 移到事务外 |
| 读缓存后写库 | 先写库再 `evict` |

## SQL

```java
// 错
wrapper.apply("name = '" + name + "'");
@Select("... LIKE '%${kw}%'")
// 对
wrapper.apply("name = {0}", name);
@Select("... LIKE CONCAT('%', #{kw}, '%')")
```

**禁止依赖「时间相等」的比较。**
`orders.order_time` 是秒精度，JDBC 声明 `Asia/Shanghai`，CI 的 MySQL 跑 UTC，
时间值会漂移，等值比较失效。要比较用 id 或范围。

分页用游标（`CursorUtils`，纯 id），不用 offset。

## 异常

```java
throw new BusinessException(ErrorCode.PARAM_ERROR, "说清是什么 + 该怎么办");
```

三条要求：说清是什么、说清怎么办、**不泄露内部细节**。

```java
// 好：前端友好，日志详细
log.warn("订单插入冲突 idemKey={}", idemKey, e);
throw new BusinessException(ERROR, "订单提交失败，请重试");
// 差：把 Duplicate entry 'YS2026...' for key 'uk_orders_number' 抛给前端
```

错误码：200 成功 / 400 参数 / 401 未登录 / 403 越权 / 404 不存在 / 600 业务拒绝。

## 缓存

```java
// 对
cacheReader.get("menu:all", 60, () -> loadFromDb());
// 错（绕过熔断与空值保护）
redisTemplate.opsForValue().get("menu:all");
```

`AdminDashboardService` 有 10 秒进程内缓存，测试用反射清，
**不要给生产加 `clearCache()`**。

## 三端隔离

```
/api/user/**   ← 顾客 token
/api/shop/**   ← 商家 token
/api/admin/**  ← 后台 token
```

跨端令牌一律 401。这是硬约束，有测试断言。

## 测试

```java
@SpringBootTest
@AutoConfigureMockMvc
class XxxTest {
    @Test
    @DisplayName("中文说清在验什么")
    void shouldXxx() throws Exception {
        // 断言 code + 关键字段 + 副作用
    }
}
```

- 用 MockMvc 打真实接口，不 mock Service
- 断言副作用（DB 真的变了吗），不只断言 `code=200`
- 并发用 `CountDownLatch` + 多线程，不用串行循环
