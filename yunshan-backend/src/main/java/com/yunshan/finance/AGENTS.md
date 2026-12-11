# AGENTS.md · 财务对账模块规约（finance）

> 上游规约：[`../../../AGENTS.md`](../../../AGENTS.md) · [`../../yunshan-backend/AGENTS.md`](../../AGENTS.md)

---

## 一、这个模块管什么

**退款、日对账、经营报表**。它是「读多写少」的模块，但每一次写都关乎钱。

| 表 | 角色 |
|---|---|
| `refund_record` | 退款流水（`uk_refund_order` 保证一单只退一次） |
| `daily_reconciliation` | 每天一行对账快照 |

报表全部从 `orders` / `payment_record` / `order_detail` 实时聚合，**不落中间表**。

**为什么不建报表汇总表**：数据量在单店级别，实时聚合毫秒级。
落汇总表就要处理「订单改了报表没更新」的一致性问题，成本远大于收益。
只有**日对账**落表，因为它需要「封账」这个动作。

---

## 二、退款：两个唯一索引必须分清

`refund_record` 上有两个唯一键：

| 索引 | 冲突含义 | 处理 |
|---|---|---|
| `uk_refund_order` | **这一单已经退过款** | 业务拒绝，告诉用户「已退过」 |
| `uk_refund_no` | 退款单号撞了 | 换号重试，不是业务错误 |

**这是 W10 订单号 bug 的同源坑**：catch 到 `DuplicateKeyException`
如果不分清是哪个键撞的，就会把「单号碰撞」误报成「已退过款」。
用户看到「已退款」但账上没钱——这比报错更糟。

```java
catch (DuplicateKeyException e) {
    if (isDuplicateRefund(e))   throw new BusinessException(ERROR, "这一单已经退过款了");
    if (isDuplicateRefundNo(e)) return retryWithNewNo(...);   // 换号重试
    throw e;
}
```

### 只做全额退款

**取舍原因**：部分退款要把「退多少、剩下的怎么算」的规则全部重构
（订单金额、券抵扣、积分抵扣都要按比例分摊），而演示场景 99% 是整单退。
所以明确标注「本系统只支持整单退款」，不做半成品。

---

## 三、对账：为什么要有「封账」

```java
buildDaily(date)   // 汇总当天数据，upsert 到 daily_reconciliation
lock(date)         // locked = 1
unlock(date)       // locked = 0（仅管理员纠错）
```

**封账的意义**：财务数据一旦核对过，就不该再变。
`buildDaily` 对 `locked=1` 的记录**拒绝重算**，防止「昨天报表今天变了」
这种让财务无法交差的情况。

**为什么保留解锁**：真出错时（比如某笔订单退款了但没重算），
必须能改。但解锁是显式动作，会留操作记录——这样「改过」是可追溯的。

---

## 四、报表口径：一处定义，不许有第二份

| 指标 | 口径 | 落在哪 |
|---|---|---|
| `grossAmount` | `status IN (2,3,4,5)` 的 `SUM(amount)` | `FinanceStatsMapper.dailySummary` |
| `refundAmount` | `refund_record` 的 `SUM(amount)` | 同上 |
| `netAmount` | gross − refund | Service 里减，不重复写 SQL |
| `avgTicket` | `ROUND(SUM/COUNT, 2)`，**除数为 0 时给 0** | 只在 SQL 里算一次 |
| 趋势 | 只查「天」粒度，周/月由 Service 累加 | `dailyTrend` |

**为什么趋势只查天**：三条不同粒度的 SQL 意味着三套口径，
迟早有一天它们对不上（周合计 ≠ 7 天日合计之和）。一条天粒度 SQL 累加上去，
报表自己就能对上。

**客单价只在 SQL 里算**：`SUM/NULLIF(COUNT,0)`。Service 里再除一遍
就是第二份实现，而且容易忘处理除零。

> 唯一的例外：CSV 导出因为要逐日累加，保留了内存里的等价计算。
> 那处代码里写了「**改口径须同步两处**」的注释。

---

## 五、环比：给文字，不给百分比

`RevenueReportVO.growthText` 是**文字**，不是数字。

**为什么**：上期收入为 0 时，百分比是 `∞` 或「+100%」——两者都是误导。
文字能说「净收入与上期不可比（上期无收入）」，这是百分比表达不了的。

---

## 六、退款钩子：让其他模块能挂上来

```java
public interface FinanceRefundHook {
    void onRefund(Long orderId);
}
```

`RefundService` 注入 `List<FinanceRefundHook>`，退款成功后逐个调用。

- 优惠券模块实现它：退款时把券退回
- 积分模块实现它：退款时扣回本单获得的积分

**为什么用 List 注入**：没有实现时是空列表，不会启动失败。
这样「先上财务、后上券」的演进路径是通的。

**钩子里抛异常不能影响退款主流程**：退款是主业务，
退券失败可以补，退款失败不行。所以每个钩子单独 try-catch 并记 error。

---

## 七、常见 FAIL 与改法

### FAIL：不区分两个唯一键

见上。这是本模块最容易犯、也最难发现的错。

### FAIL：封账后还能重算

```java
// 错：buildDaily 不管 locked
// 对：locked=1 直接抛「这一天已封账」
```

### FAIL：除零没处理

```java
// 错：total == 0 时 avgTicket 变 NaN，JSON 序列化成 null，前端显示空白
// 对：NULLIF(COUNT,0) + 兜底 0
```

### FAIL：退款钩子异常中断主流程

```java
// 错：for (hook : hooks) hook.onRefund(id);   // 一个抛异常就退款失败
// 对：每个 try-catch，失败记 error
```

---

## 八、改这个模块前自查

- [ ] 退款 catch 区分 `uk_refund_order` 与 `uk_refund_no`
- [ ] 退款状态更新用 CAS（`WHERE status IN (2,3,4)`）
- [ ] 对账对 `locked=1` 拒绝重算
- [ ] 新报表口径只在 SQL 里算一次
- [ ] 除法都用 `NULLIF(COUNT,0)`
- [ ] 环比用文字，不用百分比
- [ ] 钩子异常不影响退款主流程
- [ ] 新增接口补 `docs/api.md` + 测试

---

*本文件由 W13 建立。*
