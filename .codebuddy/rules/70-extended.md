---
description: 扩展模块规则 —— 券/积分/库存/配送/预约/财务六个模块的并发、幂等、口径
globs:
  - "yunshan-backend/src/main/java/com/yunshan/marketing/**"
  - "yunshan-backend/src/main/java/com/yunshan/member/**"
  - "yunshan-backend/src/main/java/com/yunshan/stock/**"
  - "yunshan-backend/src/main/java/com/yunshan/delivery/**"
  - "yunshan-backend/src/main/java/com/yunshan/engage/**"
  - "yunshan-backend/src/main/java/com/yunshan/finance/**"
alwaysApply: false
---

# 扩展模块规则

> 各模块详细规约见同目录 `AGENTS.md`：
> [marketing](../../yunshan-backend/src/main/java/com/yunshan/marketing/AGENTS.md) ·
> [member](../../yunshan-backend/src/main/java/com/yunshan/member/AGENTS.md) ·
> [stock](../../yunshan-backend/src/main/java/com/yunshan/stock/AGENTS.md) ·
> [delivery](../../yunshan-backend/src/main/java/com/yunshan/delivery/AGENTS.md) ·
> [engage](../../yunshan-backend/src/main/java/com/yunshan/engage/AGENTS.md) ·
> [finance](../../yunshan-backend/src/main/java/com/yunshan/finance/AGENTS.md)
>
> 评审清单：[`review/checklists/extended.md`](../../review/checklists/extended.md)（28 项）

---

## 一、并发扣减：条件写进 WHERE

这六个模块的风险不在 CRUD，在**计数类字段的并发更新**。

```java
// 对
int n = mapper.casIssue(templateId);       // SET issued_count = issued_count + 1
if (n != 1) throw new BusinessException(ERROR, "这张券领完了");
// 错
CouponTemplate t = mapper.selectById(id);
if (t.getIssuedCount() >= t.getTotalCount()) throw ...;
mapper.updateIssuedCount(id, t.getIssuedCount() + 1);
```

**判断「够不够」必须在 SQL 的 WHERE 里**，不能查出来在 Java 里 if。
先查后改在并发下有窗口，而且错误会静默积累。

### 各模块的具体点

| 模块 | 字段 | 条件 |
|---|---|---|
| marketing | `coupon_template.issued_count` | `(total_count=0 OR issued_count<total_count)` |
| member | `user_points.balance` | `balance >= #{points}` |
| stock | `dish_stock.sold_count` | `soldout=0 AND (total_stock=0 OR sold_count+qty<=total_stock)` |
| delivery | `rider.current_orders` | `current_orders < 5` |
| engage | 预约配额 | `FOR UPDATE` 二次校验 |
| finance | 订单状态 | `WHERE status IN (2,3,4)` |

### 抢占类操作要回滚

配送派单：抢到运力后如果 CAS 派单失败，必须 `decreaseLoad` 还回去。
否则骑手永久少一格运力，一天下来分配越来越偏，且查不出原因。

---

## 二、幂等：靠唯一索引，不靠先查后插

| 表 | 唯一索引 | 防什么 |
|---|---|---|
| `coupon_use_record` | `uk_coupon_use(coupon_id)` | 重复核销 |
| `user_points_log` | `uk_points_order_type(order_id,type)` | 重复发积分 |
| `delivery_task` | `uk_delivery_order(order_id)` | 一单多任务 |
| `refund_record` | `uk_refund_order(order_id)` | 重复退款 |
| `refund_record` | `uk_refund_no(refund_no)` | 单号碰撞（**不是**业务错误） |

### 一张表多个唯一键时必须区分来源

```java
// 对：分清是哪个键撞了
catch (DuplicateKeyException e) {
    if (isDuplicateRefund(e))   throw new BusinessException(ERROR, "这一单已经退过款了");
    if (isDuplicateRefundNo(e)) return retryWithNewNo(...);   // 换号重试
    throw e;
}
```

这是 W10 订单号 bug 的同源坑。不区分会把「单号碰撞」误报成「已退过款」，
用户以为退了但账上没钱。

---

## 三、金额：一处定义

```java
// 对：试算、核销、退款都调同一个方法
BigDecimal d = couponService.calcDiscount(coupon, amount);
// 错：各写一遍
```

| 口径 | 只允许定义在 |
|---|---|
| 券抵扣 | `CouponService.calcDiscount` |
| 积分换钱（100:1） | `PointsService` 顶部常量 |
| 积分抵扣上限（50%） | `calcMaxUsablePoints` |
| 客单价 | `FinanceStatsMapper` 的 SQL（`NULLIF(COUNT,0)`） |
| 趋势粒度 | 只查天，周/月 Service 累加 |

---

## 四、跨模块：接口解耦

```java
// 订单模块定义
public interface OrderDiscountProvider { ... }
// 券/积分各自实现，按 order() 排序：券=10 先算，积分=20 后算
```

**为什么**：直接注入会形成循环依赖（券要读订单，订单要算券）。

**用 `List<T>` 注入**：没有实现时是空列表，不启动失败。

**钩子异常不能影响主流程**：

```java
for (FinanceRefundHook hook : hooks) {
    try { hook.onRefund(orderId); }
    catch (Exception e) { log.error("退款钩子失败 hook={}", hook.getClass(), e); }
}
```

---

## 五、后台端模块只读

`AdminCouponController` / `AdminStockController` / `AdminDeliveryController` /
`AdminFinanceController` / `AdminMemberController` / `AdminNotificationController`
**不能有 `@PostMapping` / `@PutMapping` / `@DeleteMapping`**。

例外：`AdminFinanceController` 有对账封账/解封两个 POST —— 那是「操作」不是
「改业务数据」，且必须留操作记录。

---

## 六、前端字段必须从 VO 抄

W12 验收时踩的坑：页面把 `riderOnline` 写成 `onlineRiders`、
`payMethodText` 写成 `methodName`、`weekdayText` 写成 `weekdayName`、
`categoryName` 写成 `name`。**四处全部编译通过、测试通过，但页面上是空白。**

```bash
# 改完后端接口后跑一次交叉比对
# 收集 controller 的 @XxxMapping 与前端 api/*.js 的调用，逐个比对
```

**路径参数位置也要对齐**：`/delivery/pickup?orderId=1` 与
`/delivery/{orderId}/pickup` 是两个不同的接口，后者才是对的。

---

## 七、改这些模块前自查

- [ ] 计数更新是 CAS，条件在 WHERE 里
- [ ] 抢占失败会回滚
- [ ] 幂等靠唯一索引，多个唯一键能区分
- [ ] 金额口径只有一份实现
- [ ] 跨模块用接口，钩子异常不影响主流程
- [ ] 后台 Controller 没有写接口（除对账封账这类操作）
- [ ] 前端字段名从 VO 抄，路径参数位置对齐
- [ ] 新增接口补 `docs/api.md` + 测试
