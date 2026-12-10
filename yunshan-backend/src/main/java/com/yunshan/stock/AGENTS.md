# AGENTS.md · 库存沽清模块规约（stock）

> 上游规约：[`../../../AGENTS.md`](../../../AGENTS.md) · [`../../yunshan-backend/AGENTS.md`](../../AGENTS.md)

---

## 一、这个模块管什么

菜品**按天**的库存与沽清。

| 表 | 角色 |
|---|---|
| `dish_stock` | 一菜一天一行：总量、已售、沽清标记 |
| `stock_soldout_record` | 沽清/恢复的操作记录（谁、什么时候、为什么） |

**为什么按天**：餐饮的库存是「今天备了多少份」的概念，明天重新备。
用 `(dish_id, stock_date)` 唯一索引，天然做到日界重置，不需要定时清空。

---

## 二、三条铁律

### 1. 扣减必须原子，三个条件一票否决

```java
// 一条 SQL 里判完：没沽清 + 不超量
@Update("UPDATE dish_stock SET sold_count = sold_count + #{qty} "
      + "WHERE dish_id = ? AND stock_date = ? AND soldout = 0 "
      + "AND (total_stock = 0 OR sold_count + #{qty} <= total_stock)")
int increaseSold(...);
```

`total_stock = 0` 表示**不限量**（大多数菜不设库存），这是刻意的语义：
默认不限量，商家主动设了才限量。反过来（默认 0 = 售罄）会让所有菜一上线就卖不了。

### 2. 整单要么全扣要么全不扣

```java
@Transactional(rollbackFor = Exception.class)
public void deductForOrder(List<StockItem> items) {
    for (StockItem it : items) {
        if (mapper.increaseSold(...) != 1) {
            throw new BusinessException(ERROR, "「" + name + "」今日仅剩 N 份，请减少数量");
        }
    }
}
```

**为什么**：购物车里有 3 道菜，第 3 道不够了。如果前两道已扣成功就返回错误，
那两道菜的库存被白白扣掉——用户重试时会发现「明明还有却买不了」。

**同一个菜出现多行要先合并**：购物车可能同一道菜分两行（不同口味）。
各自判 `sold_count + 1 <= total` 都通过，但合计超量。合并后再判。

### 3. 沽清要清购物车

```java
soldout() → CAS 更新 soldout=1 → 写记录 → 删 shopping_cart 里该菜的记录
```

**为什么**：沽清后顾客在小程序看不到这道菜，但购物车里那行还在，
结算时才发现下不了单——这是把问题推给用户。清掉更干净。

---

## 三、沽清的幂等

`setSoldout` 的 SQL 带 `AND soldout <> #{soldout}`：

```sql
UPDATE dish_stock SET soldout = 1
WHERE dish_id = ? AND stock_date = ? AND soldout <> 1
```

**为什么**：并发点 10 次「沽清」，没有这个条件会写 10 条操作记录，
运维一看以为关了 10 次。加上之后只有第 1 次的影响行数是 1，
后面的返回 0，就不写记录。

---

## 四、库存与订单的边界

**订单模块当前没有调用库存扣减**。这是 W12 的现状，不是遗漏：

- `DishStockService.deductForOrder` 已实现且测过
- 但要接进下单流程，需要订单模块在 `submit` 里调一次
- 没接的原因：先保证「限量」这个功能自身正确，接线是下一步

**接线时要注意**：扣库存在下单事务里做（不是支付后），
因为待付款订单也占了份额。取消/超时关闭要 `restoreForOrder` 还回去。

---

## 五、常见 FAIL 与改法

### FAIL：先查剩余再扣

```java
// 错
DishStock s = mapper.selectOne(...);
if (s.getSoldCount() + qty > s.getTotalStock()) throw ...;
mapper.update(...);
// 对：条件写进 WHERE
if (mapper.increaseSold(...) != 1) throw ...;
```

### FAIL：默认库存设成有限值

```java
// 错：新菜默认 total_stock = 100，卖完就下架，商家懵了
// 对：默认 0 = 不限量
```

### FAIL：沽清不清购物车

留着购物车里的行 = 把「下不了单」的问题推给顾客。

---

## 六、改这个模块前自查

- [ ] 扣减是一条原子 SQL，不是先查后改
- [ ] 整单扣减在事务里，任一项失败全回滚
- [ ] 同菜多行先合并再判
- [ ] `total_stock = 0` 仍表示不限量
- [ ] 沽清会清购物车
- [ ] 沽清操作幂等（`AND soldout <> ?`）
- [ ] 取消/退款会 `restoreForOrder` 还库存
- [ ] 新增接口补 `docs/api.md` + 测试

---

*本文件由 W13 建立。*
