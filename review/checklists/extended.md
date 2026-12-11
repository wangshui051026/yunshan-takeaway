# 扩展模块评审清单（extended）

> 适用：`marketing` / `member` / `stock` / `delivery` / `engage` / `finance` 六个模块的改动。
> 上游：[`../AGENTS.md`](../AGENTS.md)
>
> 为什么单独一份而不并进 `backend.md`：这六个模块的失效模式与基础 CRUD
> 不同——它们的风险集中在**并发扣减、幂等、口径一致**三类，
> 而那些在通用后端清单里只占一行。单独成册才能问得够细。

**28 项。**

---

## 一、并发扣减（1–7）

这类问题的共同特征：**单线程测不出，且错误会静默积累**。

| # | 检查项 | 判定标准 |
|---|---|---|
| 1.1 | 计数类字段更新是 CAS 写法 | `SET x = x + ? WHERE ... AND x + ? <= 上限`，不是先查后改 |
| 1.2 | 判断「是否够」的条件在 WHERE 里 | 不是「查出来在 Java 里 if」 |
| 1.3 | 检查了影响行数 | `!= 1` 时抛业务异常，不是忽略 |
| 1.4 | 配额类操作有二次校验 | 预约/限量券需要 `FOR UPDATE` 做当前读 |
| 1.5 | 抢占类操作有回滚 | 抢运力后主操作失败，要把占的还回去 |
| 1.6 | 状态流转带前置状态条件 | `WHERE status = 期望态`，不是「先查后改」 |
| 1.7 | 有真并发测试 | `CountDownLatch` + 多线程，不是串行循环 |

---

## 二、幂等（8–13）

| # | 检查项 | 判定标准 |
|---|---|---|
| 2.1 | 重复提交靠唯一索引 | 直接 insert + catch，不是先查后插 |
| 2.2 | 一张表多个唯一键时能区分冲突来源 | 尤其 `uk_xxx_order` 与 `uk_xxx_no`（见 W10 教训） |
| 2.3 | 计数类操作幂等 | 第二次调用不重复计数（如沽清操作记录、骑手累计数） |
| 2.4 | 回退操作幂等 | 退款退券/退积分可重复调用，不重复退还 |
| 2.5 | 定时任务补发幂等 | 补发任务重跑不会重复发放 |
| 2.6 | 可空唯一列写 NULL 不写空串 | 空串会互相打架 |
| 2.7 | 撞号类操作有重试 | 订单号/券码/预约号撞了换号重试，不是直接失败 |

---

## 三、金额与口径（14–20）

| # | 检查项 | 判定标准 |
|---|---|---|
| 3.1 | 金额一律 `BigDecimal` | 没有 `double`/`float` |
| 3.2 | 比较用 `compareTo` | 没用 `equals` 比金额 |
| 3.3 | 除法处理了除零 | `NULLIF(COUNT,0)` 或 Java 侧判零 |
| 3.4 | 同一口径只有一份实现 | 例如客单价只在 SQL 里算，Service 不再除一遍 |
| 3.5 | 抵扣/折扣算法单一入口 | 试算、核销、退款都调同一个方法 |
| 3.6 | 结果保留两位小数 | `setScale(2, HALF_UP)` |
| 3.7 | 不会算出负数 | 抵扣封顶、余额扣减有下限 |

---

## 四、跨模块协作（21–24）

| # | 检查项 | 判定标准 |
|---|---|---|
| 4.1 | 用接口解耦而非直接注入 | `OrderDiscountProvider` / `FinanceRefundHook` |
| 4.2 | 扩展点是 `List<T>` 注入 | 没有实现时是空列表，不启动失败 |
| 4.3 | 钩子异常不影响主流程 | 每个钩子单独 try-catch |
| 4.4 | 钩子的执行时机正确 | 核销放事务提交后（`afterCommit`），不是事务内 |

---

## 五、报表与查询（25–26）

| # | 检查项 | 判定标准 |
|---|---|---|
| 5.1 | 报表口径只查最细粒度 | 周/月由天累加，不写三条 SQL |
| 5.2 | 大表查询走索引 | `WHERE` 列有索引；不用函数包列（如 `DATE(col) = ?`） |

---

## 六、模块边界（27–28）

| # | 检查项 | 判定标准 |
|---|---|---|
| 6.1 | 后台端模块只读 | 没有 `@PostMapping`/`@PutMapping`/`@DeleteMapping` |
| 6.2 | 前端字段名与 VO 一致 | 不是「看起来合理」的猜名 |

> **6.2 是 W12 验收时踩出来的**：写页面时把 `riderOnline` 写成 `onlineRiders`、
> `payMethodText` 写成 `methodName`、`weekdayText` 写成 `weekdayName`、
> `categoryName` 写成 `name`。四处全部编译通过、测试通过，但页面上是空白。
> 教训：**前端字段必须从 VO 抄，不能凭语义猜**。

---

## 七、验收命令

```bash
cd /d/xxxxxxxxxxxxxxxxxx/yunshan-takeaway/yunshan-backend
export JAVA_HOME='D:\xxxxxxxxxxxxxxxxxx\jdk8'
export PATH="/d/xxxxxxxxxxxxxxxxxx/jdk8/bin:/d/xxxxxxxxxxxxxxxxxx/apache-maven-3.8.8/bin:$PATH"

# 全量测试（含扩展模块）
mvn -o test

# 只跑扩展模块
mvn -o test -Dtest='com.yunshan.marketing.**,com.yunshan.member.**,com.yunshan.stock.**,com.yunshan.delivery.**,com.yunshan.engage.**,com.yunshan.finance.**'
```

### 前端字段/路径核对

改完后端接口后，必须跑一次交叉比对（W12 验收用过的脚本思路）：

```python
# 收集所有 controller 的 @XxxMapping
# 收集所有前端 api/*.js 的 .get/.post/.put/.delete 路径
# 逐个比对，路径参数位置要对齐
python tools/check_api_contract.py     # 若已实现
```

**这一步不能省**。构建不会报错、测试也测不出，只有真点或做比对才能发现。

---

## 八、评审记录模板

```markdown
## extended 清单（28 项）

| 分组 | 项数 | PASS | N/A | FAIL |
|---|---|---|---|---|
| 并发扣减 | 7 | 7 | 0 | 0 |
| 幂等 | 7 | 6 | 1 | 0 |
| 金额与口径 | 7 | 7 | 0 | 0 |
| 跨模块协作 | 4 | 3 | 1 | 0 |
| 报表与查询 | 2 | 2 | 0 | 0 |
| 模块边界 | 2 | 2 | 0 | 0 |

N/A：
- 2.5 定时任务补发 —— 本次改动不涉及补发逻辑
- 4.3 钩子异常隔离 —— 本次未新增钩子
```

---

*清单版本 v1（2026-12-10，W13 建立）。*
