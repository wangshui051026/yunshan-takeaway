# AGENTS.md · 营销模块规约（marketing）

> 上游规约：[`../../AGENTS.md`](../../../AGENTS.md) · [`../../yunshan-backend/AGENTS.md`](../../AGENTS.md)
> 表结构：[`schema-extension.sql`](../../../resources/db/schema-extension.sql) 第 17–19 张表

---

## 一、这个模块管什么

优惠券的全生命周期：**发行 → 领取 → 试算 → 核销 → 退款回退 → 过期**。

三张表分工：

| 表 | 角色 | 谁写 |
|---|---|---|
| `coupon_template` | 券的「模具」，商家发行 | 商家端 |
| `coupon` | 顾客手里的一张实体券 | 领券时插入 |
| `coupon_use_record` | 核销流水，用于对账与防重复 | 核销时插入 |

**为什么模板与券要分表**：顾客领走之后，商家改模板（改名、改面额、停用）
不该影响已经发出去的券。券是**承诺**，模板是**当前政策**，两者必须能独立演进。
所以 `coupon` 里存的是**快照**（name/type/threshold/discount 全都复制一份）。

---

## 二、三条不可妥协的规则

### 1. 领券用 CAS 扣发行量，不先查后改

```java
// 对：条件写进 WHERE，靠影响行数判断
int n = mapper.casIssue(templateId);   // UPDATE ... SET issued_count=issued_count+1
                                       // WHERE id=? AND status=1 AND (total_count=0 OR issued_count<total_count)
if (n != 1) throw new BusinessException(ERROR, "这张券领完了");
```

**为什么**：限量 2 张的券被 10 个人同时领，先查后改会让 10 个人都读到
「还剩 2 张」，然后都插入成功——超发 5 倍。CAS 让只有 2 次更新成功。

### 2. 限领校验要用 `FOR UPDATE` 做当前读

```java
// 对：当前读，看得到别人刚提交的行
int owned = mapper.countUserCouponsForUpdate(templateId, userId);
```

**为什么**：RR 隔离级别下，普通 `SELECT COUNT(*)` 读的是事务开始时的快照。
「同一个人并发领 5 次」时，5 个事务都读到 count=0，都判定「没超限领」。
`FOR UPDATE` 强制当前读并把行锁住，第二个事务会等第一个提交后才算。

### 3. 核销要靠唯一索引兜底

`coupon_use_record` 上有 `uk_coupon_use(coupon_id)`。

```java
// 对：直接插，撞了说明重复核销
try {
    useRecordMapper.insert(record);
} catch (DuplicateKeyException e) {
    throw new BusinessException(ERROR, "这张券已经用过了");
}
```

**为什么**：CAS 更新 `status 1→2` 已经能防住大部分重复，但 CAS 与「插流水」
之间有时间窗。唯一索引是最后一道，成本几乎为零。

---

## 三、抵扣计算：一个方法，不许有第二份实现

`CouponService.calcDiscount(coupon, orderAmount)` 是**唯一入口**。

| 券类型 | 算法 | 边界 |
|---|---|---|
| 1 满减 | `amount >= threshold` 才减 `discount` | 刚好等于门槛也要能用（`compareTo >= 0`） |
| 2 折扣 | `amount × (1 - discountRate)` | **必须设封顶** `maxDiscount`，否则 2000 元的单打 85 折要亏 300 |
| 3 无门槛 | 直接减 `discount` | 不能减成负数（`capTo`） |

**为什么只能有一份**：结算页试算、下单核销、售后退款三处都要算抵扣。
如果各写一遍，迟早出现「试算抵 10 元，实际扣 8 元」——顾客会截图投诉。
而且这种不一致极难测出，因为三处都能各自跑通。

---

## 四、退款回退

`revert(orderId)` 要做三件事，**且必须可重复调用**：

1. `coupon.status` 从 2 改回 1
2. `coupon.order_id` 置 NULL
3. `coupon_use_record.reverted` 置 1（**不删记录**，留痕）

**为什么不删流水**：对账要能看到「这张券被用过后又退回来了」，
删掉就看不出这张券曾经流过一单。而且删了之后无法重算历史报表。

**为什么必须幂等**：退款链路可能被重试（用户点两次、定时任务补跑）。
第二次进来券已经是 status=1，再改一次没有副作用——这就是幂等。

---

## 五、过期

`CouponExpireScheduler` 每天凌晨 3 点把「status=1 且 expire_time < now」改成 3。

**为什么用定时任务而不是查询时动态判断**：顾客的「我的券」列表要做
「还有几张可用」的统计，如果每次查询都 `WHERE expire_time > NOW()`，
索引就用不上了（函数在列上）。定时刷状态让查询走 `(user_id, status)` 索引。

代价是过期判断最多延迟一天。**这是刻意的取舍**：券的有效期是天级的，
差几小时不影响体验；但列表页的响应速度每天都在被感知。

---

## 六、接口清单与受众

| 端 | 前缀 | 权限 |
|---|---|---|
| 顾客 | `/api/user/coupon/**` | 领券、我的券、可用券、试算 |
| 商家 | `/api/shop/coupon/**` | 模板 CRUD、上下架、统计 |
| 后台 | `/api/admin/coupon/**` | **只读**：模板列表、详情、统计、核销流水 |

**后台只读**是硬约束（与 `AdminDishReviewTest` 同一条边界）。
`AdminCouponController` 里没有任何 `@PostMapping` / `@PutMapping` / `@DeleteMapping`。

> 测试断言方式要注意：`PUT /api/admin/coupon/template/1` 会返回
> **HTTP 200 + body.code=500**（全局异常处理器把一切包成 200）。
> 断言「没有写入口」要同时接受「HTTP 405/404」和「body.code != 200」两种形态。

---

## 七、常见 FAIL 与改法

### FAIL：先查发行量再插入

```java
// 错
CouponTemplate t = mapper.selectById(id);
if (t.getIssuedCount() >= t.getTotalCount()) throw ...;
mapper.updateIssuedCount(id, t.getIssuedCount() + 1);
// 对
if (mapper.casIssue(id) != 1) throw ...;
```

### FAIL：抵扣算法写了两份

```java
// 错：Service 里一份、Controller 里又算一遍
// 对：Controller 只调 service.calcDiscount()
```

### FAIL：删除模板不检查已发券

```java
// 错：直接删，顾客手里的券变成孤儿
// 对：countLiveCoupons() > 0 就拒绝，并给出两条出路（停用 / 等过期）
```

---

## 八、改这个模块前自查

- [ ] 涉及发行量的更新是 CAS 写法，不是先查后改
- [ ] 限领校验用了 `FOR UPDATE`
- [ ] 抵扣计算只调 `calcDiscount`，没有第二份实现
- [ ] 后台 Controller 没有写接口
- [ ] 退款回退可重复调用（幂等）
- [ ] 新增接口同时在 `docs/api.md` 补一行
- [ ] 新增分支有测试（尤其边界：刚好满门槛、刚好第十张）

---

*本文件由 W13 建立。改动需与根级六条铁律保持一致。*
