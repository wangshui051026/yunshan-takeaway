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

## 四、与订单的接线（W14 已完成）

订单流程通过 `OrderStockProvider` 接口调用本模块，实现在
`stock/service/OrderStockProviderImpl`。

### 接线点

| 时机 | 调用 | 位置 |
|---|---|---|
| 下单 | `occupy(orderId, lines)` | `UserOrderService.submit`，明细落库后、清购物车前 |
| 顾客取消 | `release(orderId, lines)` | `UserOrderService.cancel`，CAS 之后 |
| 超时关闭 | `release` | `OrderTimeoutTask.scan` |
| 支付时发现超时 | `release` | `UserOrderService.pay` |

**为什么扣库存在下单而不是支付后**：待付款订单也占了份额。
如果等支付才扣，10 个顾客同时下单最后只有 1 个付钱，其余 9 个的名额
在整个待付款期间都被虚占着，别人买不到。

**为什么传 `OrderLine` 而不是纯菜品**：套餐要靠 `setmeal_dish` 展开成子菜，
那张表只有本模块能读。订单侧不展开、原样传进来，由本模块统一处理 ——
「套餐怎么算库存」只在一个地方有答案。

### 接线时踩的两个真坑

**坑 1：死锁**。320 并发下单出现 8 次 `Deadlock found`。
所有请求都在更新同一道菜的行，MySQL 检测到锁等待环路杀事务。
两道防线：
- `normalize` 里按 `dishId` 升序排列再扣 —— 统一加锁顺序，环路不可能形成
- `increaseSoldWithRetry` 死锁重试 3 次（退避 10/20/40ms）

**坑 2：批量预检**。原来每题一道菜查一次库存行，接线后调用频率从
「偶尔」变成「每单一次」，事务明显变长。改成 `ensureRowsExist`
一次 SELECT 查全部、只给缺的插。

### 不做的事

- 不做「预占 + 定时释放」：那是电商秒杀的做法，外卖单量级用不上
- 不做「库存快照回放」：`sold_count` 是累加值，取消靠 `decreaseSold` 减回去，
  两者都有 `>= qty` 的下限保护，不会变成负数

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
