# AGENTS.md · 支付流水包规约（payment）

> 上游规约：[`../../../AGENTS.md`](../../../AGENTS.md) · [`../../yunshan-backend/AGENTS.md`](../../AGENTS.md)
>
> 本包只有 3 个文件（entity / mapper / service），但它是「钱」的落点，
> 一个字段写错就会让对账和退款全错。所以单独成册。

---

## 一、这个包管什么

`payment_record` 表：每一笔成功支付的流水。

| 文件 | 职责 |
|---|---|
| `entity/PaymentRecord.java` | 流水字段 |
| `mapper/PaymentRecordMapper.java` | 空接口，继承 `BaseMapper`（无自定义 SQL） |
| `service/PaymentRecordService.java` | `findByOrderId` / `save` 两个方法 |

**「写入」不在这个包里**：`UserOrderService.pay` 构造 `PaymentRecord` 后调
`paymentRecordService.save(record)`。本包只提供读写能力，不判断该不该付钱。

---

## 二、三条硬约束

### 1. `order_id` 唯一索引是「一单只付一次」的最后防线

```java
// UserOrderService.pay 里
paymentRecordService.save(record);   // 撞 uk_pay_order → DuplicateKeyException
```

`pay` 的 catch 分支必须**回读已成功的流水**返回幂等结果，而不是报「支付失败」。
W14 修过一次：原实现回读不到就抛「支付失败，请重试」，
会诱导用户在第一次已成功的情况下再付一次。

**回读要重试**：撞唯一索引说明另一个事务正在写、可能还没提交，
紧接着回读在 RR 隔离下读不到。现在是重试 3 次（间隔 40ms），
仍读不到就提示「正在处理，请刷新订单页确认，不要重复支付」。

### 2. `idempotency_key` 写 null 不写空串

唯一索引允许多个 NULL，只允许一个空串。写空串会让第二笔正常订单插不进去。
用 `UserOrderService.trimToNull()`，不要自己判空。

### 3. 流水是「不可变事实」，没有 update / delete

`PaymentRecordService` 只有 `save` 和 `findByOrderId`。
退款不改这条流水，而是另写 `refund_record`（见 `finance/AGENTS.md`）。
这样「收了多少 / 退了多少 / 净收入」三段账各自独立，随时能算清。

---

## 三、金额口径

| 字段 | 含义 |
|---|---|
| `amount` | 该笔实收金额（= `orders.amount`，优惠前的原价；优惠只影响 `payableAmount` 的展示） |
| `status` | 1 成功 |
| `pay_method` | 1 模拟微信 / 2 模拟支付宝 |

对账时 `grossAmount` 取 `status IN (2,3,4,5)` 的 `orders.amount` 之和，
与 `payment_record` 的 `SUM(amount)` 应一致；不一致就是漏写流水。
这个一致性由 `finance/AGENTS.md` 的日对账兜。

---

## 四、改这个包前自查

- [ ] 没有给 `PaymentRecordService` 加 update / delete 方法
- [ ] 新字段如果是唯一索引列，空值写 null 不写空串
- [ ] 涉及「重复支付」的分支，回读失败时不会诱导用户再付
- [ ] 新增接口补 `docs/api.md` + 测试
