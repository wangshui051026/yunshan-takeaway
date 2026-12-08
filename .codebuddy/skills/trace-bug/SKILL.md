---
name: trace-bug
description: 从现象追到根因的排查流程。当用户报告 bug、贴报错日志、说「这个不对」「为什么会这样」「偶发」「本地好的 CI 挂了」时使用。强调先证明现象再改代码，以及区分「环境问题」和「代码问题」。
license: MIT
allowed-tools: Bash, Read, Grep, Glob
metadata:
  version: 1.0.0
  project: yunshan-takeaway
---

# trace-bug · 根因排查流程

**核心原则：先证明现象，再改代码。**
跳过证明直接改，改对了是运气，改错了会引入新 bug 且原来的还在。

---

## 第 0 步：把现象写清楚

在动手前，用一句话写下：

```
现象：<什么时候><做什么><看到什么>
期望：<应该是什么>
范围：<只有某个接口？某个端？偶发还是必现？>
```

写不出来说明还没搞清楚，先去复现。

---

## 第 1 步：判断是哪一类问题

| 特征 | 类别 | 去哪查 |
|---|---|---|
| 必现，报错明确 | 代码 bug | 第 2 步 |
| 必现，但报错含糊 | 信息被吞了 | 第 3 步 |
| **偶发**，本地不复现 | 并发 / 概率 | 第 4 步 |
| **只有 CI 挂**，本地绿 | 环境差异 | 第 5 步 |
| 数据不对但没报错 | 状态 / 脏数据 | 第 6 步 |

分类错了会走很多弯路。**先分类，再动手。**

---

## 第 2 步：必现的代码 bug

### 2.1 最小复现

```bash
cd /d/xxxxxxxxxxxxxxxxxx/yunshan-takeaway
# 起后端
cd yunshan-backend && mvn -o spring-boot:run
# 打那个接口
curl -s -X POST http://localhost:8080/api/... -H "Content-Type: application/json" -d '...'
```

**先用 curl 复现，别急着开前端。** 前端多一层，会把问题复杂化。

### 2.2 二分定位

```bash
git log --oneline -10          # 什么时候开始的
git bisect start               # 如果不知道哪个 commit 引入的
```

### 2.3 确认是不是自己刚改的

```bash
git stash
# 重跑
git stash pop
```

- stash 后正常 → 你的改动
- stash 后仍不正常 → 之前就有

---

## 第 3 步：报错含糊，信息被吞了

**这是本项目踩过最值钱的一类。**

### 症状

前端看到「操作失败」「请重试」这类话，日志里也找不到具体原因。

### 为什么

```java
// 反模式：把具体异常压成通用错误
catch (DuplicateKeyException e) {
    throw new BusinessException(ERROR, "订单提交失败，请重试");
    // 真实原因（哪个唯一键撞了）永久丢失
}
```

### 怎么查

1. **打开 SQL 日志**：`application.yml` 里 mybatis 的 `log-impl` 设为 `StdOutImpl`
2. **在 catch 块临时加日志**（不要提交）：
   ```java
   catch (Exception e) {
       log.error("真实异常", e);
       throw e;
   }
   ```
3. **看异常链的 `getMostSpecificCause()`**，不是 `getMessage()`

### 然后顺手修信息损失

修完 bug 后，**把「日志详细、前端友好」这条补上**：

```java
catch (DuplicateKeyException e) {
    log.warn("订单插入冲突 idemKey={} number={}", idemKey, order.getNumber(), e);
    throw new BusinessException(ERROR, "订单提交失败，请重试");   // 前端仍友好
}
```

### 本项目的真实案例（W10）

| 项 | 内容 |
|---|---|
| 前端看到 | 「订单提交失败，请重试」 |
| 真实原因 | 订单号同秒碰撞，撞了 `uk_orders_number` |
| 为什么看不到 | catch 只按 `idempotencyKey` 回查，撞号时回查为空 |
| 代价 | 多花一轮排查 |

---

## 第 4 步：偶发问题（本地不复现）

### 4.1 先算概率，别靠运气

偶发往往是因为**条件没被满足**，不是随机。

问三个问题：

1. 触发条件是什么？（并发？特定数据？特定时序？）
2. 本地为什么不满足？（跑得慢？数据少？单线程？）
3. 怎么**主动制造**这个条件？

### 4.2 用并发测试主动制造

```java
CountDownLatch start = new CountDownLatch(1);
CountDownLatch done = new CountDownLatch(16);

for (int t = 0; t < 16; t++) {
    new Thread(() -> {
        start.await();                      // 一起放行，压进同一时刻
        for (int i = 0; i < 20; i++) { /* 触发操作 */ }
        done.countDown();
    }).start();
}
start.countDown();
done.await(180, TimeUnit.SECONDS);
```

**关键：`start.countDown()` 让所有线程同时开跑。**
串行循环 200 次是没用的——压力被摊开到几秒里，每秒只剩几单。

### 4.3 本项目的真实案例（W10）

| 尝试 | 结果 | 为什么不行 |
|---|---|---|
| 串行下 200 单 | 全绿 | 跑 6 秒，每秒几单，撞不上 |
| 16 线程并发 320 单 | 稳定 3 例失败 | ✅ 压进同一秒 |

---

## 第 5 步：只有 CI 挂

### 5.1 先列出所有环境差异

| 维度 | 本地 | CI |
|---|---|---|
| 时区 | Asia/Shanghai | **UTC** |
| 数据 | 15 笔演示订单 | 从 schema 重建 |
| 并发度 | 单线程 | 取决于 CPU |
| 文件系统 | NTFS（大小写不敏感） | ext4（敏感） |
| 服务 | 本机 MySQL/Redis | docker 容器 |

### 5.2 逐个排除

```bash
# 时区（最常见的元凶）
mysql -uroot -p123456 -e "SELECT @@global.time_zone, @@session.time_zone;"
```

### 5.3 本项目的两次教训

**W8：游标分页**
- 根因：`order_time` 秒精度 + JDBC `Asia/Shanghai` vs CI MySQL UTC
- 表现：同秒订单翻页重复
- 修法：游标只用自增 id，彻底不碰时间

**W10：订单号碰撞**
- 根因：4 位随机数 + CI 一秒 59 单
- 表现：偶发 600
- 修法：随机数加长 + 区分冲突来源 + 重试

### 5.4 通用规律

> 任何依赖「时间相等」的 SQL，在 CI 上行为都可能不同。
> 任何「随机 + 唯一索引」的组合，在高并发下都要算碰撞概率。

---

## 第 6 步：数据状态问题

### 6.1 先看真实数据，别猜

```bash
mysql -uroot -p123456 yunshan -e "SELECT id, number, status, idempotency_key FROM orders ORDER BY id DESC LIMIT 5;"
```

### 6.2 常见

| 症状 | 原因 |
|---|---|
| `Duplicate entry ''` | 空串写进唯一索引列 |
| 翻页重复/遗漏 | 用了 offset 分页 |
| 数字对不上 | 前端自己算钱了 |
| 缓存不更新 | 写完库没 evict |

### 6.3 复位后再验一次

```bash
cd /d/xxxxxxxxxxxxxxxxxx/yunshan-takeaway
cmd.exe /c "scripts\reset-demo-data.cmd"
```

脏数据会制造假 bug。**复位后不复现的，多半是脏数据问题，不是代码问题。**

---

## 第 7 步：修完之后

### 7.1 必须写能复现的测试

修 bug 不带测试 = 下次还会犯。

```java
@Test
@DisplayName("<描述那个 bug 会怎样>")
void shouldNotDoBadThing() {
    // 这个测试在修复前必须红，修复后必须绿
}
```

### 7.2 反向验证测试有效

把修复临时改回去，确认测试变红。

### 7.3 记录根因

在 commit message 里写清：

```
fix(order): 订单号同秒碰撞导致偶发 600

根因：number = 秒级时间戳 + 4 位随机数，同一秒只有 10000 种取值。
CI 一秒下 59 单，碰撞必然；本地一秒几单，撞不上。
更糟的是 catch 只按 idempotencyKey 回查，撞号时回查为空，
把「订单号重复」误报成「提交失败，请重试」。

修法：...
```

### 7.4 回写规范

踩到的坑如果类别是新的，加进 `review/checklists/` 对应清单。

---

## 输出格式

```
现象：<一句话>
分类：<代码bug / 偶发 / CIonly / 数据>
根因：<一句话，精确到具体条件和机制>
证据：<怎么证明的——命令输出、日志行、测试结果>
修法：<改了什么>
验证：<哪个测试从红变绿>
回写：<加了什么规范/检查项>
```

**没有「证据」那一行的结论，不算根因，只是猜测。**
