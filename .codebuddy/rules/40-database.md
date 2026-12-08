---
description: 数据库与 SQL 改动规则 —— 表结构、索引、唯一约束的坑
globs:
  - "yunshan-backend/src/main/resources/db/**"
  - "yunshan-backend/**/mapper/**"
alwaysApply: false
---

# 数据库规则

> 评审清单：[`review/checklists/database.md`](../../review/checklists/database.md)

## 表结构约定

| 项 | 约定 |
|---|---|
| 主键 | `id BIGINT AUTO_INCREMENT PRIMARY KEY` |
| 时间 | `create_time` / `update_time`，DB 默认值或 MP 自动填充 |
| 软删除 | `deleted` 字段，不做物理删除（历史订单要能查） |
| 金额 | `DECIMAL(10,2)`，**不用** `FLOAT`/`DOUBLE` |

## 索引

- 高频 WHERE 列必须有索引（`user_id`、`status`、`order_time`）
- 组合索引区分度高的在前：`(user_id, order_time)` 不是反过来
- 有 `(a, b)` 就不需要单独 `(a)`
- 唯一约束用 `UNIQUE KEY` 表达，不靠应用层保证

## 两个必须记住的坑

### 坑 1：可空唯一列必须写 null

MySQL 唯一索引允许多个 NULL，**只允许一个空串**。

```java
// 错：第二笔没传幂等键的订单会撞 Duplicate entry '' for key 'uk_orders_idem'
order.setIdempotencyKey(dto.getIdempotencyKey() == null ? "" : ...);
// 对
order.setIdempotencyKey(trimToNull(dto.getIdempotencyKey()));
```

涉及列：`orders.idempotency_key`、`payment_record.pay_no`、
`payment_record.order_id`。

### 坑 2：一张表多个唯一键，要能区分冲突来源

`orders` 上有：
- `uk_orders_number`（订单号）
- `uk_orders_idem`（幂等键）

catch `DuplicateKeyException` 时如果只按幂等键回查，
撞号时回查为空，会**把「订单号重复」误报成「提交失败，请重试」**。
W10 的 bug 就是这么藏的。

```java
// 正解：先按幂等键回读，命中走幂等；未命中说明是其他唯一键冲突（订单号）
Order existing = findByIdempotencyKey(idemKey);
if (existing != null) return existing;
// 换号重试
```

## 不要依赖「时间相等」

```sql
-- 错：秒精度 + 时区差异会让等值比较失效（CI 的 MySQL 是 UTC）
WHERE order_time = #{time}
-- 对
WHERE id < #{cursorId}
-- 或
WHERE order_time >= #{start} AND order_time < #{end}
```

## 改表结构后

1. 更新 `schema.sql` **和** `demo_data.sql`
2. 实际跑一次建库 + 灌数据
3. 跑全量测试
4. `reset-demo-data.cmd` 复位

## 当前 16 张表

`employee` `category` `dish` `dish_flavor` `setmeal` `setmeal_dish`
`user` `address_book` `shopping_cart` `orders` `order_detail`
`payment_record` `dish_review` `shop_config` `operation_log` `message`
