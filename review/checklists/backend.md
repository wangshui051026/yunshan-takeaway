# 后端评审清单（backend）

> 适用：`yunshan-backend/**` 的改动。
> 上游：[`../AGENTS.md`](../AGENTS.md) · 模块规约：[`../../yunshan-backend/AGENTS.md`](../../yunshan-backend/AGENTS.md)

**24 项。逐条判定 PASS / N/A / FAIL。**

---

## 一、分层（1–6）

| # | 检查项 | 判定标准 |
|---|---|---|
| 1.1 | Controller 无业务逻辑 | 没有 if/else 业务分支、没有循环、没有事务注解 |
| 1.2 | Controller 无 SQL | 没有注入 Mapper，没有拼条件 |
| 1.3 | Service 不碰 `HttpServletRequest` | 当前用户从 `LoginContext` 取 |
| 1.4 | Mapper 无业务判断 | 没有 `CASE WHEN` 决定业务分支；没有在 SQL 里做权限判断 |
| 1.5 | 命名符合约定 | 写操作 = `XxxManageService`，读操作 = `XxxQueryService` |
| 1.6 | 没有跨模块直接调别人的 Mapper | 要跨模块用对方的 Service |

---

## 二、金额与状态（7–11）

| # | 检查项 | 判定标准 |
|---|---|---|
| 2.1 | 金额由后端算 | 明细价从 DB 取，没信任 `dto.getAmount()` 作为计算依据 |
| 2.2 | 前端金额只做校验 | 与后端算出不一致时抛错，没静默修正 |
| 2.3 | 金额用 `BigDecimal` | 没用 `double` / `float` 做钱的计算 |
| 2.4 | 状态迁移用 CAS | `UPDATE ... WHERE id=? AND status=?`，检查影响行数 == 1 |
| 2.5 | 无「先查后改」状态写法 | 没有 `selectById` → `setStatus` → `updateById` 的模式 |

---

## 三、事务（12–15）

| # | 检查项 | 判定标准 |
|---|---|---|
| 3.1 | `@Transactional` 带 `rollbackFor = Exception.class` | 没有裸 `@Transactional` |
| 3.2 | 事务范围最小 | 没有把外部 HTTP 调用、日志、无关查询包进事务 |
| 3.3 | 事务内不发 WebSocket | 用 `TransactionSynchronization.afterCommit` |
| 3.4 | 事务内不读缓存后写库 | 顺序是「写库 → 失效缓存」 |

---

## 四、幂等与唯一约束（16–18）

| # | 检查项 | 判定标准 |
|---|---|---|
| 4.1 | 幂等靠唯一索引 | 直接 insert + catch `DuplicateKeyException`，不是先查后插 |
| 4.2 | catch 冲突时区分来源 | `orders` 有两个唯一键（number / idem），要能区分是哪个撞了 |
| 4.3 | 唯一索引列空值写 null | 用 `trimToNull()` 转 null，不写 `""`（空串会互相打架） |

---

## 五、SQL（19–21）

| # | 检查项 | 判定标准 |
|---|---|---|
| 5.1 | 无字符串拼 SQL | 没有 `"..." + userInput + "..."`；`${}` 只用于非用户输入（如排序列白名单） |
| 5.2 | LIKE 用 `CONCAT('%', #{x}, '%')` | 不用 `'%${x}%'` |
| 5.3 | 无依赖「时间相等」的比较 | 时区差异会让等值比较失效（CI 是 UTC）。要比较用 id 或范围 |

---

## 六、异常与错误信息（22–24）

| # | 检查项 | 判定标准 |
|---|---|---|
| 6.1 | 错误信息说清「是什么 + 怎么办」 | 不是「操作失败」这种空话 |
| 6.2 | 错误信息不泄露内部细节 | 没有表名、SQL、堆栈、唯一索引名出现在给前端的 msg 里 |
| 6.3 | 日志保留了根因 | 前端友好，**日志详细**。catch 块要 log 出真实异常 |

> 6.3 是 W10 的教训：订单号撞了却报「提交失败，请重试」，
> 日志里也看不到「订单号重复」，排查多花一轮。

---

## 七、缓存（附加，不计入 24 项，但必须看）

| # | 检查项 | 判定标准 |
|---|---|---|
| C1 | 走 `CacheAsideReader` | 没有直接 `redisTemplate.opsForValue()` |
| C2 | 写操作后主动失效 | 不等 TTL 自然过期 |
| C3 | 没为测试加生产接口 | 没有 `clearCache()` 这类仅供测试的端点 |

---

## 八、常见 FAIL 与改法

### FAIL：Service 里出现 `HttpServletRequest`

```java
// 错
public void doSomething(HttpServletRequest req) {
    Long userId = (Long) req.getAttribute("userId");
}

// 对
public void doSomething() {
    Long userId = LoginContext.requireUserId();
}
```

理由：定时任务和测试没有 request，Service 带 request 参数就没法被它们调用。

### FAIL：错误信息泄露内部

```java
// 错
catch (DuplicateKeyException e) {
    throw new BusinessException(ERROR, e.getMessage());
    // 前端看到：Duplicate entry 'YS2026...' for key 'uk_orders_number'
}

// 对
catch (DuplicateKeyException e) {
    log.warn("订单插入冲突 idemKey={}", idemKey, e);   // 日志留全
    throw new BusinessException(ERROR, "订单提交失败，请重试");  // 前端友好
}
```

### FAIL：先查后插做幂等

```java
// 错：并发下有窗口
Order exist = findByKey(key);
if (exist != null) return exist;
orderMapper.insert(order);

// 对
try {
    orderMapper.insert(order);
} catch (DuplicateKeyException e) {
    return findByKey(key);
}
```

---

## 九、评审记录模板片段

```markdown
## backend 清单（24 项）

| 分组 | 项数 | PASS | N/A | FAIL |
|---|---|---|---|---|
| 分层 | 6 | 6 | 0 | 0 |
| 金额与状态 | 5 | 5 | 0 | 0 |
| 事务 | 4 | 3 | 1 | 0 |
| 幂等 | 3 | 3 | 0 | 0 |
| SQL | 3 | 2 | 1 | 0 |
| 异常 | 3 | 3 | 0 | 0 |

N/A：
- 3.2 事务范围 —— 本次改动无事务
- 5.3 时间相等比较 —— 本次无时间条件 SQL
```

---

*清单版本 v1（2026-12-08）。新增踩坑类型时在对应分组追加一条并升版本号。*
