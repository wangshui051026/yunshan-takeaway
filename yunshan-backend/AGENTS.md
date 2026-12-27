# AGENTS.md · 后端模块规约（yunshan-backend）

> 上游规约：[`../AGENTS.md`](../AGENTS.md)。本文只讲**后端特有的**东西。
> 六条铁律（金额只信后端 / 状态走 CAS / 幂等靠唯一索引 / 空串转 null /
> 新接口带测试 / 跑完复位）在根级已写，这里不重复。

---

## 一、分层与职责

```
com.yunshan
├── common/          公共设施（无业务）← 有独立 AGENTS.md
│   ├── aspect/      切面：ShopAuditAspect（商家写操作审计）
│   ├── cache/       CacheAsideReader（通用缓存 + 30s 熔断）
│   ├── config/      Jackson / MyBatis-Plus / Web / CORS
│   ├── exception/   BusinessException + GlobalExceptionHandler
│   ├── interceptor/ JWT 拦截器（三端受众隔离）
│   ├── result/      Result<T> + ErrorCode
│   ├── security/    RateLimiter（JwtTokenProvider 在 security/ 包）
│   ├── constant/    OrderStatus（7 态矩阵）
│   ├── vo/          CursorPage / LoginVO
│   └── util/        MoneyUtils / CursorUtils / MaskUtils
├── security/        登录主体与 JWT（Audience / JwtTokenProvider / LoginContext）
├── admin/           后台端：controller / service / mapper / entity / dto / vo
├── shop/            商家端：同上
├── user/            顾客端：同上
├── payment/         支付流水（user 与 shop 共用）← 有独立 AGENTS.md
├── mock/            MockPayComponent（本地模拟支付网关）
├── scheduler/       定时任务（超时未支付自动取消）
└── websocket/       OrderNotifier（来单推送）← 有独立 AGENTS.md
```

### 包级规约索引

改哪个包，先读那个包的 `AGENTS.md`（共 9 份）：

| 包 | 规约 |
|---|---|
| `common/` | [`src/main/java/com/yunshan/common/AGENTS.md`](src/main/java/com/yunshan/common/AGENTS.md) |
| `payment/` | [`src/main/java/com/yunshan/payment/AGENTS.md`](src/main/java/com/yunshan/payment/AGENTS.md) |
| `websocket/` | [`src/main/java/com/yunshan/websocket/AGENTS.md`](src/main/java/com/yunshan/websocket/AGENTS.md) |
| `marketing/` | [`src/main/java/com/yunshan/marketing/AGENTS.md`](src/main/java/com/yunshan/marketing/AGENTS.md) |
| `member/` | [`src/main/java/com/yunshan/member/AGENTS.md`](src/main/java/com/yunshan/member/AGENTS.md) |
| `stock/` | [`src/main/java/com/yunshan/stock/AGENTS.md`](src/main/java/com/yunshan/stock/AGENTS.md) |
| `delivery/` | [`src/main/java/com/yunshan/delivery/AGENTS.md`](src/main/java/com/yunshan/delivery/AGENTS.md) |
| `engage/` | [`src/main/java/com/yunshan/engage/AGENTS.md`](src/main/java/com/yunshan/engage/AGENTS.md) |
| `finance/` | [`src/main/java/com/yunshan/finance/AGENTS.md`](src/main/java/com/yunshan/finance/AGENTS.md) |

**为什么基础包也要单独写**：`common/` 是 189 个接口的底座
（拦截器、异常包装、缓存熔断、金额工具都在这里），
只在目录树里出现一行，等于没有「改之前必须读」的落点。

---

### 三条分层纪律

1. **Controller 不写业务**。只做：接参 → 调 Service → 包 Result。
   参数校验用 `@Valid` + 注解，不写 if-null 链。

2. **Service 不碰 HttpServletRequest**。当前用户从 `LoginContext` 拿，
   不从 request 里抠。这样 Service 可以被定时任务和测试直接调用。

3. **Mapper 只放 SQL**。业务判断不许下沉到 SQL 里的 CASE WHEN——
   那会让规则散落两处，改一处忘一处。

### 命名约定（跟着已有代码走，别自创）

| 后缀 | 含义 | 例子 |
|---|---|---|
| `XxxManageService` | **写**操作，规则重、有事务 | `SetmealManageService` |
| `XxxQueryService` | **读**操作，可加缓存 | `DishQueryService` |
| `XxxService` | 读写混合或轻量 | `CartService` |
| `XxxDTO` | 入参 | `OrderSubmitDTO` |
| `XxxVO` | 出参 | `OrderSubmitVO` |

新增一个业务域时，照 `SetmealManageService` 的完整路子走：
`entity` → `mapper` → `ManageService`（规则写注释讲「为什么」）→
`QueryService` → `Controller` → `api.md` 补一行 → **同时写测试**。

---

## 二、事务

### 什么时候开事务

有**两次以上写操作**且必须一起成功才开。单条 insert/update 不用。

```java
@Transactional(rollbackFor = Exception.class)   // 必须显式 rollbackFor
public void submit(...) { ... }
```

`rollbackFor = Exception.class` 不能省。默认只回滚 `RuntimeException`，
业务里抛 `Exception` 时会静默提交。

### 事务里不能做的事

| 禁止 | 为什么 |
|---|---|
| 发 WebSocket 通知 | 事务还没提交，前端收到推送去查库会查不到。用 `TransactionSynchronization.afterCommit` |
| 调外部 HTTP | 事务期间持有连接，慢调用会拖死连接池 |
| 读缓存后写库 | 缓存可能是旧值，写完库缓存又变旧。先写库再删缓存 |

`OrderNotifier` 的调用点就是反面教材的正例：注册 `afterCommit` 回调，
提交后才推。

---

## 三、SQL 与 MyBatis-Plus

### 允许的写法

- `LambdaQueryWrapper` 做条件拼接（能编译期检查字段名）
- `@Select` / `@Update` 注解写简单 SQL
- XML 写多表 JOIN

### 禁止的写法

```java
// 错 1：字符串拼 SQL
wrapper.apply("name = '" + name + "'");        // 注入
// 对：用占位符
wrapper.apply("name = {0}", name);

// 错 2：${} 拼用户输入
@Select("SELECT * FROM dish WHERE name LIKE '%${kw}%'")   // 注入
// 对
@Select("SELECT * FROM dish WHERE name LIKE CONCAT('%', #{kw}, '%')")
```

项目已做过 SQL 注入核验（`docs/security-review.md` S6），
当前无注入点，**别在新增代码里破这个记录**。

### 分页

用**游标分页**，不用 offset 分页。原因：offset 在数据量大时越翻越慢，
且新数据插入会导致翻页重复/遗漏。

游标实现见 `common/util/CursorUtils.java`，**游标只用自增 id**。

> 历史教训：最初用「时间 + id」做游标，本地 120 例全绿，CI 连挂两次。
> 根因是 `orders.order_time` 秒精度 + JDBC `serverTimezone=Asia/Shanghai`
> 而 CI 的 MySQL 跑 UTC，时间值漂移导致等值比较失效。
> **任何依赖「时间相等」的 SQL，在 CI 上行为都可能不同。**

---

## 四、异常与错误码

```java
throw new BusinessException(ErrorCode.PARAM_ERROR, "具体说清哪里错了");
```

### 错误信息的三条要求

1. **说清是什么**，不说「操作失败」
2. **说清该怎么办**，例如「请刷新菜单后重试」
3. **不泄露内部细节**，不把 SQL 异常、堆栈、表名抛给前端

```java
// 好
throw new BusinessException(ERROR, "订单金额校验失败：页面金额 56.00，实际应付 58.00，请刷新菜单后重试");
// 差
throw new BusinessException(ERROR, "参数错误");
// 更差（泄露内部）
throw new BusinessException(ERROR, "Duplicate entry 'YS2026...' for key 'uk_orders_number'");
```

最后这条尤其重要：W10 的订单号 bug 之所以难查，就是因为 catch 块把
「订单号重复」压成了「提交失败，请重试」，**真实原因被藏起来了**。
以后 log 里要能看到根因，前端提示保持用户友好即可。

### 错误码

| Code | 含义 |
|---|---|
| 200 | 成功 |
| 400 | 参数错误 |
| 401 | 未登录 / token 失效 |
| 403 | 越权 |
| 404 | 不存在 |
| 600 | 业务规则拒绝 |

---

## 五、缓存

`CacheAsideReader` 是唯一入口，别自己写 `redisTemplate.opsForValue()`。

```java
// 对
String menu = cacheReader.get("menu:all", 60, () -> loadMenuFromDb());
// 错（绕过熔断与空值保护）
String menu = redisTemplate.opsForValue().get("menu:all");
```

### 关键设计

- **30 秒熔断**：Redis 连续失败后暂停访问，避免每次请求都等超时
- **主动失效**：菜单变更时 `cacheReader.evict("menu:all")`，不等 60s 自然过期
- **与 `ShopConfigService` 共用熔断计时器**：这是刻意的，避免两套独立的熔断状态

### 测试里清缓存

`AdminDashboardService` 有 10 秒进程内缓存（`cached` / `cachedAt` 私有字段）。
测试里用反射清：

```java
Field f = AdminDashboardService.class.getDeclaredField("cached");
f.setAccessible(true);
f.set(service, null);
```

**不要为了测试方便给生产加 `clearCache()` 接口**。这是刻意的取舍。

---

## 六、三端受众隔离

同一个后端服务三个端，靠 JWT 里的 `audience` 区分，靠拦截器强制。

### 路径前缀 = 受众

```
/api/user/**    → 顾客（JWT audience=user）
/api/shop/**    → 商家（audience=shop）
/api/admin/**   → 后台（audience=admin）
```

**跨端令牌一律 401**。后台令牌打 `/api/shop/**` 必须被拒，
这不是「顺便隔离」，是有测试断言的硬约束。

### 新增接口时检查

- 路径前缀对了吗？（决定谁能调）
- 方法上需要 `@RequireRole` 之类的标注吗？
- 返回的 VO 里有没有不该给这个端看的字段？（如成本价、其他门店数据）

---

## 七、审计切面

`ShopAuditAspect` 自动记录商家端**写操作**到 `operation_log`，
带 `source` 列区分来源。

### 不要审计读操作

会把表灌满，审计价值递减。这是 W6 的明确决定。

### 新增商家写接口时

确认切点覆盖到了。切点按 `@PostMapping` / `@PutMapping` / `@DeleteMapping`
在 `com.yunshan.shop.controller` 下匹配，**新 Controller 放在这个包下就自动覆盖**，
放别处就要改切点表达式。

---

## 八、测试怎么写

### 位置与命名

```
src/test/java/com/yunshan/{module}/XxxTest.java
```

按**模块**分目录（`user` / `shop` / `admin` / `e2e`），跟主代码包结构对齐。

### 用 MockMvc 打真实接口

不用 `@MockBean` mock 掉 Service——那样测的是 mock 不是代码。
项目现在的 122 例全部走 `MockMvc` + 真实 DB + 真实 Redis（Redis 挂了自动 skip）。

```java
@SpringBootTest
@AutoConfigureMockMvc
class XxxTest {
    @Autowired private MockMvc mockMvc;

    @Test
    @DisplayName("中文说清这条用例在验什么")
    void shouldDoSomething() throws Exception {
        // given
        String token = login("13800138000");
        // when
        mockMvc.perform(post("/api/user/xxx").header("Authorization", "Bearer " + token))
        // then
               .andExpect(jsonPath("$.code").value(200));
    }
}
```

### 测试的四个要求

1. **`@DisplayName` 用中文说清在验什么**，不写「test1」
2. **断言要有意义**：断言 `code=200` 之外，还要断言**关键字段值**
   和**副作用**（DB 里真的多了一行吗？状态真的变了吗？）
3. **并发场景用真并发**：`CountDownLatch` + 多线程。
   串行循环 200 次测不出并发 bug——压力被摊开了。
4. **测完清理**：或依赖 `reset-demo-data.cmd`

### 反例（都真实发生过）

```java
// 反例 1：只断言成功，不断言副作用
.andExpect(jsonPath("$.code").value(200));
// 问题：返回 200 但什么都没写进去，测试照样绿

// 反例 2：串行循环测并发
for (int i = 0; i < 200; i++) { submit(); }
// 问题：跑了 6 秒，每秒只有几单，恰好吃不到那个碰撞条件
```

---

## 九、跑测试

```bash
export JAVA_HOME='D:\xxxxxxxxxxxxxxxxxx\jdk8'
export PATH="/d/xxxxxxxxxxxxxxxxxx/jdk8/bin:/d/xxxxxxxxxxxxxxxxxx/apache-maven-3.8.8/bin:$PATH"
cd yunshan-backend

mvn -o test                    # 全量 122 例，约 45 秒
mvn -o test -Dtest=XxxTest     # 单个类
mvn -o test -Dtest=XxxTest#method   # 单个方法

# 跑完必做
cd .. && cmd.exe /c "scripts\reset-demo-data.cmd"
```

### 覆盖率

```bash
mvn -o test jacoco:report      # 报告在 target/site/jacoco/index.html
```

门禁规则见 `pom.xml` 的 jacoco 插件配置。

---

## 十、编译不过时先查这些

| 症状 | 原因 |
|---|---|
| `无效的目标发行版: 9` | `JAVA_HOME` 不是 JDK8 |
| `找不到符号: var` | 用了 Java 10+ 的 `var`，改回显式类型 |
| `Lombok 注解无效` | IDEA 没装 Lombok 插件，或 `annotationProcessorPaths` 缺失 |
| 启动报 `Access denied for user` | MySQL 没起或口令不是 123456 |
| 启动报 `Unable to connect to Redis` | Redis 没起（但主链路仍可用，只是慢） |
| 测试全红且报数据冲突 | 上一轮测试没复位，先跑 `reset-demo-data.cmd` |

---

*改动本文需与 `../AGENTS.md` 的铁律保持一致。*
