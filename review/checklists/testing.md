# 测试评审清单（testing）

> 适用：**任何**改动的提交前检查（没测试的改动不算完成）。
> 上游：[`../AGENTS.md`](../AGENTS.md) · 模块规约：[`../../yunshan-backend/AGENTS.md`](../../yunshan-backend/AGENTS.md) 第八节

**14 项。**

---

## 一、覆盖（1–5）

| # | 检查项 | 判定标准 |
|---|---|---|
| 1.1 | 新接口有对应测试 | 每个新增 `@PostMapping`/`@PutMapping`/`@DeleteMapping` 都有用例 |
| 1.2 | 新分支有测试 | 新增的 if/else 分支各有覆盖 |
| 1.3 | 边界条件有测试 | 空集合、0 金额、超长字符串、越权访问 |
| 1.4 | 异常路径有测试 | 业务拒绝（600）、未登录（401）、越权（403）都验过 |
| 1.5 | 没有「改了实现但测试没红」 | 反向验证：故意改错一行，确认有测试红 |

> 1.5 是 W8 的教训：把 `LIMIT 200` 换掉后 107 个测试**一个都没红**，
> 说明那个接口从来没被覆盖。

---

## 二、断言质量（6–9）

| # | 检查项 | 判定标准 |
|---|---|---|
| 2.1 | 断言了副作用 | 不只断言 `code=200`，还验 DB 里真的变化了 |
| 2.2 | 断言了关键字段值 | 不只看状态码，还看返回的金额/状态/条数 |
| 2.3 | 有负向断言 | 「不该发生」的事也断言了（如越权后原数据没变） |
| 2.4 | 并发用真并发 | `CountDownLatch` + 多线程，不是串行循环 |

> 2.4 是 W10 的教训：串行下 200 单跑了 6 秒，每秒只有几单，
> 恰好躲开了要测的碰撞条件。改成 16 线程并发 320 单才稳定复现。

---

## 三、可读性与可维护（10–12）

| # | 检查项 | 判定标准 |
|---|---|---|
| 3.1 | `@DisplayName` 用中文说清验什么 | 不是 `test1` / `shouldWork` |
| 3.2 | given / when / then 结构清晰 | 不是一坨代码 |
| 3.3 | 测试之间无顺序依赖 | 单独跑任何一个都能过 |

---

## 四、执行（13–14）

| # | 检查项 | 判定标准 |
|---|---|---|
| 4.1 | 全量测试绿 | `mvn -o test` 输出 `Failures: 0, Errors: 0` |
| 4.2 | 跑完复位数据 | `reset-demo-data.cmd` 执行过 |

---

## 五、覆盖率怎么看

```bash
cd yunshan-backend
mvn -o test jacoco:report
# 报告：target/site/jacoco/index.html
```

### 判读规则

| 覆盖率 | 含义 |
|---|---|
| 行覆盖 < 50% | 不及格，说明大量代码没被跑到 |
| 行覆盖 50–70% | 及格线，重点看**分支覆盖**是否有漏洞 |
| 行覆盖 > 70% | 良好 |

**但覆盖率不等于质量**。100% 覆盖也可能是：
所有测试都只断言 `code=200`，实现全错也全绿。
所以 2.1 / 2.2 / 2.3 三条比覆盖率数字更重要。

---

## 六、本项目的测试基线

| 指标 | 当前值 |
|---|---|
| 测试类 | 25 |
| 用例数 | 122 |
| 测试代码行 | 5,214 |
| 主代码行 | 30,156 |
| 测试/主代码比 | 17.3% |

### 分层覆盖情况

| 层 | 覆盖方式 | 状态 |
|---|---|---|
| 后端 API | MockMvc + 真实 DB + 真实 Redis | 122 例 |
| 小程序数据链路 | `tools/mp_e2e_probe.py` | 49 项 |
| 小程序渲染 | `tools/mp_live_walk.js` | 22 项 |
| 小程序闭环 | `tools/mp_order_flow.js` | 25 项 |
| 商家端 UI | 无自动化 | **缺口** |
| 后台端 UI | 无自动化 | **缺口** |

前端两个 Web 端没有自动化测试，靠走查兜底。这是已知缺口，
新增前端逻辑时优先补「能被后端测试覆盖的部分」（把规则放后端）。

---

## 七、常见 FAIL 与改法

### FAIL：只断言成功

```java
// 错：实现里什么都没写，测试也绿
.andExpect(jsonPath("$.code").value(200));

// 对：验副作用
.andExpect(jsonPath("$.data.status").value(6));
// 再查一次 DB
mockMvc.perform(get("/api/user/order/" + id))
       .andExpect(jsonPath("$.data.order.cancelReason").value("顾客主动取消"));
```

### FAIL：串行循环测并发

```java
// 错
for (int i = 0; i < 200; i++) { submitOrder(); }

// 对
CountDownLatch start = new CountDownLatch(1);
for (int t = 0; t < 16; t++) {
    new Thread(() -> { start.await(); for (int i = 0; i < 20; i++) submitOrder(); }).start();
}
start.countDown();
```

---

## 八、评审记录模板片段

```markdown
## testing 清单（14 项）

| 分组 | 项数 | PASS | N/A | FAIL |
|---|---|---|---|---|
| 覆盖 | 5 | 5 | 0 | 0 |
| 断言质量 | 4 | 4 | 0 | 0 |
| 可读性 | 3 | 3 | 0 | 0 |
| 执行 | 2 | 2 | 0 | 0 |

执行结果：
- mvn -o test：Tests run: 122, Failures: 0, Errors: 0, Skipped: 0
- reset-demo-data.cmd：OK

反向验证（1.5）：
把 insertOrderWithNumberRetry 的 NUMBER_RETRY 改成 0，
OrderNumberUniqueTest 立刻红 —— 说明该测试真的在测这条路径。
```

---

*清单版本 v1（2026-12-08）。*
