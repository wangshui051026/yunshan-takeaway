# 数据库评审清单（database）

> 适用：`yunshan-backend/src/main/resources/db/**`、Mapper SQL、索引变更。
> 上游：[`../AGENTS.md`](../AGENTS.md)

**12 项。**

---

## 一、表结构（1–4）

| # | 检查项 | 判定标准 |
|---|---|---|
| 1.1 | 有主键且自增 | 每张表 `id BIGINT AUTO_INCREMENT PRIMARY KEY` |
| 1.2 | 有 `create_time` / `update_time` | 且由 DB 默认值或 MP 自动填充维护 |
| 1.3 | 软删除用 `deleted` 字段 | 不用物理删除（历史订单要能查） |
| 1.4 | 字段类型选得合适 | 金额 `DECIMAL(10,2)`，不用 `FLOAT`/`DOUBLE` |

---

## 二、索引（5–8）

| # | 检查项 | 判定标准 |
|---|---|---|
| 2.1 | 查询条件有索引 | 高频 WHERE 列（`user_id`、`status`、`order_time`）都有 |
| 2.2 | 组合索引顺序正确 | 区分度高的在前；`(user_id, order_time)` 不是反过来 |
| 2.3 | 唯一约束用唯一索引表达 | 幂等键、订单号、`(order_id, dish_id)` 都是 `UNIQUE KEY` |
| 2.4 | 没有冗余索引 | 有 `(a, b)` 就不需要单独的 `(a)` |

---

## 三、唯一约束的坑（9–10）

| # | 检查项 | 判定标准 |
|---|---|---|
| 3.1 | 可空唯一列写入 null 而非 `""` | MySQL 允许多个 NULL，只允许一个空串 |
| 3.2 | 一张表有多个唯一键时，业务代码能区分冲突来源 | 否则会把 A 冲突误报成 B 冲突 |

> 3.2 直接对应 W10 的 bug：`orders` 有 `uk_orders_number` 和 `uk_orders_idem`，
> catch 到冲突只按幂等键回查，撞号时回查为空，于是误报「提交失败」。

---

## 四、变更流程（11–12）

| # | 检查项 | 判定标准 |
|---|---|---|
| 4.1 | 改表结构后重建库 | `schema.sql` + `demo_data.sql` 都更新，并实际跑一次 |
| 4.2 | 迁移脚本可重复执行 | 用 `DROP TABLE IF EXISTS` 或幂等 DDL，不靠手工 |

---

## 五、当前表清单（16 张）

| 表 | 用途 | 关键索引 |
|---|---|---|
| `employee` | 员工（商家/后台） | `uk_employee_username` |
| `category` | 分类 | `idx_category_type` |
| `dish` | 菜品 | `idx_dish_category` |
| `dish_flavor` | 菜品口味 | `idx_flavor_dish` |
| `setmeal` | 套餐 | `idx_setmeal_category` |
| `setmeal_dish` | 套餐-菜品关联 | `uk_setmeal_dish` |
| `user` | 顾客 | `uk_user_phone` |
| `address_book` | 地址 | `idx_address_user` |
| `shopping_cart` | 购物车 | `idx_cart_user` |
| `orders` | 订单 | `uk_orders_number`、`uk_orders_idem`、`idx_orders_user`、`idx_orders_status` |
| `order_detail` | 订单明细 | `idx_detail_order` |
| `payment_record` | 支付流水 | `uk_pay_order`、`uk_pay_idem` |
| `dish_review` | 评价 | `uk_review_order_dish` |
| `shop_config` | 门店配置 | `uk_config_key` |
| `operation_log` | 操作日志 | `idx_log_time`、`idx_log_source` |
| `message` | 消息（预留） | — |

---

## 六、常见 FAIL 与改法

### FAIL：唯一列写空串

```java
// 错
order.setIdempotencyKey(dto.getIdempotencyKey() == null ? "" : dto.getIdempotencyKey());
// 第二笔没传幂等键的订单会撞：Duplicate entry '' for key 'uk_orders_idem'

// 对
order.setIdempotencyKey(trimToNull(dto.getIdempotencyKey()));
```

### FAIL：靠「时间相等」做条件

```sql
-- 错：order_time 是秒精度，时区差异会让等值比较失效
WHERE order_time = #{time}
-- 对：用 id 或范围
WHERE id < #{cursorId}
-- 或
WHERE order_time >= #{start} AND order_time < #{end}
```

---

## 七、评审记录模板片段

```markdown
## database 清单（12 项）

| 分组 | 项数 | PASS | N/A | FAIL |
|---|---|---|---|---|
| 表结构 | 4 | 0 | 4 | 0 |
| 索引 | 4 | 0 | 4 | 0 |
| 唯一约束 | 2 | 0 | 2 | 0 |
| 变更流程 | 2 | 0 | 2 | 0 |

N/A：本次改动纯 Java 逻辑，无 DDL / SQL / 索引变更
```

---

*清单版本 v1（2026-12-08）。*
