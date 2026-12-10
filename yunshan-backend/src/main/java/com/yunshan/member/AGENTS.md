# AGENTS.md · 会员积分模块规约（member）

> 上游规约：[`../../../AGENTS.md`](../../../AGENTS.md) · [`../../yunshan-backend/AGENTS.md`](../../AGENTS.md)
> 表结构：[`schema-extension.sql`](../../../resources/db/schema-extension.sql) 第 20–22 张表

---

## 一、这个模块管什么

积分与会员等级：**获得 → 抵扣 → 升级 → 兑换 → 退款扣回**。

| 表 | 角色 |
|---|---|
| `user_points` | 每个用户一行：余额、累计、等级 |
| `user_points_log` | 流水，每笔变动一条，可追溯 |
| `member_level_rule` | **配置**（5 档规则），不是业务数据 |

**为什么余额要单独存一列，而不是每次 `SUM(流水)`**：
积分是高频查询（每个页面都可能要显示余额），求和算余额在流水涨到几万条时
会明显变慢。冗余一列 `balance` 换来查询走唯一索引，代价是必须在同一事务里
维护一致性——这个代价值得付。

**为什么保留 `total_earned`（只增不减的累计）**：等级判定看的是「历史共获得多少」，
不是「现在还剩多少」。否则用户花掉积分就掉级，体验很糟。

---

## 二、四条铁律

### 1. 发放靠唯一索引防重复，不靠先查后插

`user_points_log` 上有 `uk_points_order_type(order_id, type)`。

```java
// 对：直接插，撞了说明这单的积分已经发过
try {
    logMapper.insert(log);
} catch (DuplicateKeyException e) {
    return;  // 已发过，静默返回
}
```

**为什么**：下单支付的链路会被重试（用户点两次、定时补发任务重跑）。
先查后插在并发下有一个窗口，会发出两份积分。唯一索引是 DB 层保证，没有窗口。

### 2. 扣减用条件更新，余额不能为负

```java
// 对：条件写进 WHERE
int n = mapper.deduct(userId, points);  // UPDATE ... SET balance = balance - ? WHERE user_id=? AND balance >= ?
if (n != 1) throw new BusinessException(ERROR, "积分不够");
```

**为什么**：积分是「资产」，扣成负数意味着系统凭空创造了负债。
条件更新让「余额不足」由 DB 判定，不存在并发漏判。

### 3. 退款要扣回，但不能扣成负数

```java
// 退款时：先扣本单获得的积分；如果用户已经花掉了，只扣到 0
```

**为什么**：用户得了 100 分、花了 80 分、然后退款——只能扣回剩下的 20 分。
硬扣成 -80 会让账户永久报废。这个取舍写进注释里，因为它看起来「不严谨」。

### 4. 等级是算出来的，不是存的

等级由 `total_earned` 推导（`MemberLevelService.levelOf`），
`user_points.level` 只是**缓存**，`MemberLevelScheduler` 每天重算一次。

**为什么不实时算**：等级查询很多（会员列表要排序、结算要算折扣），
每次都跑「遍历 5 档规则比较门槛」是浪费。缓存一列 + 每天重算足够。

---

## 三、积分与金额的换算口径

| 规则 | 值 | 为什么 |
|---|---|---|
| 积分换钱 | **100 积分 = 1 元** | 好算，用户心算得出 |
| 单笔最多抵扣 | **订单金额的 50%** | 防止「积分当钱花」把客单价拉爆 |
| 积分倍率 | 按等级 1.0–1.5 | 高等级用户得积分更快 |

**这三个数不许散落在代码里**。兑换比例在 `PointsService` 顶部常量，
抵扣上限在 `calcMaxUsablePoints` 里算——改口径只改这两处。

---

## 四、与订单模块的对接

本模块实现 `OrderDiscountProvider`（订单模块定义的扩展点）：

```java
public class PointsOrderDiscountProvider implements OrderDiscountProvider {
    @Override public int order() { return 20; }   // 券是 10，先算券
    @Override public DiscountResult calculate(DiscountRequest req) { ... }
    @Override public void onOrderCreated(Long orderId, BigDecimal original, BigDecimal applied) { ... }
}
```

**`order()` 返回 20 是刻意的**：券（10）先算，积分（20）后算。
这样积分按「券后金额」抵扣，用户少花积分。

**为什么不直接注入 `PointsService` 到订单模块**：那会形成循环依赖
（积分要读订单、订单要算积分）。用接口，依赖方向是单向的。

---

## 五、发积分的时机：为什么有个定时任务

订单模块**没有「支付成功」钩子**（只有下单时的 `onOrderCreated`，那时还没付钱）。

所以积分发放走两条路：
1. `PointsSettleScheduler` 每 60 秒扫「已支付但无 type=1 流水」的订单，幂等补发
2. 将来支付模块提供 afterPay 钩子时，接到 `settleOrderPoints` 实时化

**定时任务不是临时方案，是兜底**。即使有了实时钩子，定时任务也要留着——
钩子可能因为进程重启、消息丢失而没跑到，兜底任务能补上。

---

## 六、常见 FAIL 与改法

### FAIL：先查余额再扣

```java
// 错：并发下两个请求都读到 100，都扣 80，余额变 -60
UserPoints p = mapper.selectByUserId(uid);
if (p.getBalance() < points) throw ...;
// 对
if (mapper.deduct(uid, points) != 1) throw ...;
```

### FAIL：等级门槛硬编码

```java
// 错：if (totalEarned >= 2000) return 3;
// 对：levelOf 查 member_level_rule 表
```

**为什么**：运营随时可能调门槛（比如双十一前把黄金降到 1500）。
写死在代码里意味着改一次要发一次版。

### FAIL：退款把积分扣成负数

```java
// 错：balance -= earned;
// 对：只扣到 0，并在流水里注明「部分扣回」
```

---

## 七、改这个模块前自查

- [ ] 发放走唯一索引，没有先查后插
- [ ] 扣减是条件更新
- [ ] 退款扣回不会扣成负数
- [ ] 等级门槛从表里读，不硬编码
- [ ] 积分换钱的比例只在一处定义
- [ ] 新增流水类型时同步更新 `type` 的枚举注释
- [ ] 新增接口补 `docs/api.md` + 测试

---

*本文件由 W13 建立。*
