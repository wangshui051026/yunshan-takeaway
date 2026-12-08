---
description: 测试规则 —— 覆盖要求、断言质量、并发测试写法
globs:
  - "yunshan-backend/src/test/**"
  - "tools/**"
alwaysApply: false
---

# 测试规则

> 完整版：[`review/checklists/testing.md`](../../review/checklists/testing.md)

## 何时必须有测试

触发以下**任何一条**，同一次提交里必须带测试：

- 新增接口（`@PostMapping` / `@PutMapping` / `@DeleteMapping`）
- 新增业务分支（if/else）
- 修 bug（**先写能复现 bug 的测试，再修**）

没有测试的实现不算完成。

## 断言必须验副作用

```java
// 错：实现里什么都没写，测试也绿
.andExpect(jsonPath("$.code").value(200));

// 对：验状态 + 再查一次确认落库
.andExpect(jsonPath("$.data.status").value(6));
mockMvc.perform(get("/api/user/order/" + id))
       .andExpect(jsonPath("$.data.order.cancelReason").value("顾客主动取消"));
```

## 并发测试要用真并发

```java
// 错：串行循环，压力被摊到 6 秒里，每秒只剩几单
for (int i = 0; i < 200; i++) submitOrder();

// 对：16 线程 + CountDownLatch 同时放行
CountDownLatch start = new CountDownLatch(1);
CountDownLatch done = new CountDownLatch(16);
for (int t = 0; t < 16; t++) {
    new Thread(() -> {
        start.await();
        for (int i = 0; i < 20; i++) submitOrder();
        done.countDown();
    }).start();
}
start.countDown();
done.await(180, TimeUnit.SECONDS);
```

> W10 教训：串行 200 单跑 6 秒仍全绿，改成并发 320 单才稳定复现。
> **「跑很多次」不等于「测到了」。**

## 反向验证（证明测试真的在测）

改完关键逻辑，故意把实现改错一行，确认有测试变红。
如果全绿，说明那段逻辑没被覆盖。

例子：把 `NUMBER_RETRY` 改成 0，`OrderNumberUniqueTest` 必须红。

## 命名与结构

```java
@Test
@DisplayName("中文说清在验什么")
void shouldDoSomethingWhenCondition() throws Exception {
    // given
    // when
    // then
}
```

`@DisplayName` 不写 `test1` / `shouldWork`。

## 执行

```bash
export JAVA_HOME='D:\xxxxxxxxxxxxxxxxxx\jdk8'
export PATH="/d/xxxxxxxxxxxxxxxxxx/jdk8/bin:/d/xxxxxxxxxxxxxxxxxx/apache-maven-3.8.8/bin:$PATH"
cd yunshan-backend
mvn -o test              # 全量 122 例
mvn -o test -Dtest=Xxx   # 单个类
cd .. && cmd.exe /c "scripts\reset-demo-data.cmd"   # 必做
```

## 小程序走查

| 层 | 命令 | 项数 |
|---|---|---|
| 数据链路 | `python tools/mp_e2e_probe.py` | 49 |
| 页面渲染 | `node tools/mp_live_walk.js` | 22 |
| 下单闭环 | `node tools/mp_order_flow.js` | 25 |

脚本会真下单真支付，**跑完都要复位**。

## 已知缺口

商家端 / 后台端 Web UI **无自动化测试**，靠走查兜底。
所以：能放后端的规则就放后端，让后端测试覆盖到。
