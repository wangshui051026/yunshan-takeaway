# AGENTS.md · 互动模块规约（engage）

> 上游规约：[`../../../AGENTS.md`](../../../AGENTS.md) · [`../../yunshan-backend/AGENTS.md`](../../AGENTS.md)

---

## 一、这个模块管什么

四块「轻业务」：**预约单 / 收藏 / 浏览历史 / 站内消息**。

放在一个模块里，是因为它们都是「围绕顾客的行为记录」，
各自只有一两张表，拆成四个模块会让包结构比代码还重。

| 子模块 | 表 | 特点 |
|---|---|---|
| 预约 | `reservation` | 有配额、有营业时段、有状态机 |
| 收藏 | `user_favorite` | 幂等，重复收藏不报错 |
| 浏览历史 | `user_browse_history` | 同目标只留最近一条 |
| 站内消息 | `notification` | 只增不改（除已读标记） |

---

## 二、预约：唯一有并发风险的部分

### 配额要双重校验

```java
@Transactional(rollbackFor = Exception.class)
public Long create(Long userId, ReservationCreateDTO dto) {
    assertSlotBookable(dto);              // 粗判：营业时段、日期范围
    int occupied = mapper.countOccupied(date, time);
    if (occupied >= CAPACITY) throw ...;
    long id = insert(...);                 // 插入
    int again = mapper.countOccupiedForUpdate(date, time);   // 当前读，再数一次
    if (again > CAPACITY) throw ...;       // 超了就整单回滚
    return id;
}
```

**为什么要数两次**：RR 隔离级别下，第一次 `countOccupied` 读的是快照。
20 个人抢最后一个名额，20 个事务都读到 19，都插入成功。

第二次 `countOccupiedForUpdate` 用 `FOR UPDATE` 做当前读并锁行，
第一个事务看到 20 就回滚了，后面的依次回滚。**靠事务回滚兜底**，
不是靠第一次的判断。

### 时段占用的口径

`status IN (1 待确认, 2 已确认, 3 已完成)` 都算占用，只有 `4 已取消` 释放。

**为什么已完成也算**：商家下午翻历史时段，如果显示「全空」，
与实际接待量对不上，会被误以为数据丢了。

### 预约单号

格式 `YY` + yyyyMMdd + 4 位随机，靠 `uk_reservation_no` 防重，
撞了换号重试（同订单号的做法）。

---

## 三、收藏：不校验目标存在

```java
add(userId, type, id) {
    try { mapper.insert(...); }        // 直接插
    catch (DuplicateKeyException e) { /* 已收藏，幂等忽略 */ }
}
```

**为什么不查菜品是否存在**：收藏是高频动作，每次都多查一次库不划算。
脏收藏（收藏了已删除的菜）在展示时用 `onSale=false` 标成「已下架」兜住。

**这是刻意的取舍**：高频路径上宁可容忍一点脏数据，
也不要每次都多一次查询。而预约相反（要校验），因为预约是**承诺**，
承诺一个做不出的菜没有意义。

---

## 四、浏览历史：同目标只留一条

```java
record(userId, type, id) {
    int n = mapper.updateViewTime(...);   // 先试更新
    if (n == 0) {
        try { mapper.insert(...); }
        catch (DuplicateKeyException e) { mapper.updateViewTime(...); }  // 并发插入
    }
}
```

**为什么要 upsert 而不是每次插新行**：一个人看同一道菜 20 次，
历史列表里出现 20 条同样的记录，那是噪音不是历史。

**为什么先 update 再 insert**：update 命中时是最省的（一条 SQL）。

---

## 五、站内消息：只增不改

设计上消息是**不可变**的，唯一可变的字段是 `read_flag`。

**为什么不做「撤回」**：消息是通知，撤回会让用户困惑
（「刚才那条说订单已完成，怎么没了」）。发错了就再发一条解释。

**前端角标用 `unreadCount`**，不要拉全量列表去数——那是 O(n) 的浪费。

---

## 六、常见 FAIL 与改法

### FAIL：预约只判一次配额

见上，必须 `FOR UPDATE` 再判一次。

### FAIL：收藏重复时报错

```java
// 错：抛「已收藏」——用户点第二次就报错，体验差
// 对：静默幂等，返回当前状态
```

### FAIL：浏览历史每次插新行

会让列表被同一道菜刷屏。

### FAIL：消息做物理删除

用户删了就没了，之后查不到「我收到过什么」。
如果确实要删，用软删除列。

---

## 七、改这个模块前自查

- [ ] 预约配额有 `FOR UPDATE` 二次校验
- [ ] 预约时段占用口径是 `status IN (1,2,3)`
- [ ] 收藏插入吞 `DuplicateKeyException`（幂等）
- [ ] 浏览历史是 upsert，不是每次插新行
- [ ] 消息不做物理删除
- [ ] 新增接口补 `docs/api.md` + 测试

---

*本文件由 W13 建立。*
