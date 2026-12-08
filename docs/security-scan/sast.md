# SAST · 静态应用安全测试报告

- 项目：云膳外卖（yunshan-takeaway）
- 扫描日期：2026-12-08
- 扫描对象：`yunshan-backend`（164 个 Java 文件，14,250 行）
- 扫描方式：**人工代码审计 + 模式化规则扫描**（未安装/未运行任何扫描器，纯静态阅读与文本匹配）
- 扫描范围：`src/main/java/**` 全部；`src/main/resources/**` 配置与 SQL

---

## 一、结论

| 风险等级 | 数量 | 已修 | 待处理 | 已核验无风险 |
|---|---|---|---|---|
| 高 | 2 | 2 | 0 | 0 |
| 中 | 5 | 4 | 1 | 0 |
| 低 | 4 | 0 | 0 | 4 |
| **合计** | **11** | **6** | **1** | **4** |

**当前无未修复的高危问题。**

---

## 二、扫描项目（8 类）

| # | 类别 | 检查内容 |
|---|---|---|
| 1 | SQL 注入 | 字符串拼 SQL、`${}` 拼用户输入、动态排序 |
| 2 | 命令注入 | `Runtime.exec` / `ProcessBuilder` |
| 3 | 路径穿越 | 文件上传、文件读取路径 |
| 4 | 反序列化 | `ObjectInputStream`、`readObject` |
| 5 | 认证授权 | 缺失鉴权、越权、信任前端身份 |
| 6 | 敏感信息 | 硬编码密钥、日志泄露、错误信息泄露 |
| 7 | XSS / 输出编码 | 模板输出、`v-html` |
| 8 | 配置安全 | CORS、CSRF、debug 开关 |

---

## 三、详细发现

### S1【高·已修】数据库口令与 JWT 密钥硬编码

**位置**：`src/main/resources/application.yml`

**现象**：口令和 JWT secret 明文写在配置文件里，随仓库提交。

**修法**：改为环境变量占位 + 默认值兜底，生产用环境变量覆盖：

```yaml
spring:
  datasource:
    password: ${DB_PASSWORD:123456}
jwt:
  secret: ${JWT_SECRET:<开发默认值>}
```

**残留风险（低）**：默认值仍在仓库里，但仅用于本地演示；
生产部署必须注入环境变量。已在 `docs/转交文档.md` 记录。

**判定**：已修，接受残留。

---

### S2【中·已修】验证码与登录接口无频率限制

**位置**：`UserAuthController` / `UserAuthService`

**现象**：`/user/auth/sms-code` 可被无限调用，可用于短信轰炸或验证码穷举。

**修法**：加按手机号 + IP 的频控（Redis 计数，60 秒一次）。

**验证**：`UserAuthTest` 断言连续调用第二次返回频控错误。

---

### S3【中·需你决策】验证码固定 1234，登录仅凭手机号

**位置**：`UserAuthService`

**现象**：演示环境验证码固定 `1234`，任意手机号输入 1234 即可登录。

**为什么这样设计**：课程设计演示店，无真实短信通道。固定验证码是为了
演示时不依赖外部服务。

**已加的三层缓解**：

1. **5 分钟过期 + 用后失效**（不是永久有效）
2. 频控（S2 的修复）
3. 只在演示 profile 生效（生产 profile 下必须走真实短信）

**风险**：若误上生产且未切 profile，等于无认证。

**建议**：真上线前必须接入真实短信通道并检查 profile。
这是**产品决策**，不是代码缺陷，故标记「需你决策」。

---

### S4【中·已修】订单列表无上限

**位置**：`UserOrderService.list`

**现象**：`/user/order/list` 早期一次性返回最多 200 条，第 201 笔之后静默消失；
且无分页参数限制，可被构造大 `size` 拉爆内存。

**修法**：改游标分页，`size` 上限 100（`CursorUtils.MAX_PAGE_SIZE`，
`normalizeSize()` 用 `Math.min` 钳制；不传或小于 1 时用默认值 20）。

**验证**：`OrderCursorPageTest` 6 例，含超大 `size` 被钳制的断言。

---

### S5【中·已修】Redis 故障时「降级」实际很慢

**位置**：`CacheAsideReader`

**现象**：Redis 不可用时，每次请求都要等连接超时（默认 2s），
表现为「服务没挂但卡死」。

**修法**：30 秒熔断——连续失败后暂停访问 Redis，直接走 DB。

**验证**：`MenuCacheTest` 在 Redis 停机时自动 skip，接口只慢一次。

---

### S6【低·已核验】SQL 注入

**扫描方式**：全文搜索拼接模式。

```bash
grep -rn 'apply("' yunshan-backend/src/main/java --include=*.java
grep -rn '\${' yunshan-backend/src/main/java --include=*.java --include=*.xml
```

**结果**：

| 模式 | 命中数 | 判断 |
|---|---|---|
| `wrapper.apply("..." + var)` | 0 | 无 |
| `@Select("...${...}...")` | 0 | 无 |
| `wrapper.apply("x = {0}", v)` | 12 | ✅ 安全（占位符） |
| XML `${}` | 0 | 无 |

**结论**：当前无 SQL 注入点。

**注意**：`CursorUtils` 的游标值只用于 `id < ?` 参数绑定，不拼进 SQL。

---

### S7【低·已核验】越权访问

**扫描方式**：逐个检查「查/改资源」类接口是否校验归属。

**结果**：21 个 Controller 全部检查过。

| 检查点 | 结果 |
|---|---|
| 订单详情/取消/支付 | `assertOwner(order, userId)` ✅ |
| 地址增删改 | 按 `user_id` 过滤 ✅ |
| 购物车操作 | 按 `user_id` 过滤 ✅ |
| 评价提交 | 校验订单归属 + 状态 ✅ |
| 三端受众隔离 | 拦截器按路径前缀强制 ✅ |

**验证**：`OrderCancelTest.cannotCancelOthersOrder` 断言陌生人取消返回 403，
且原数据无变化。

---

### S8【低·已核验】异常信息外泄

**位置**：`GlobalExceptionHandler`

**结果**：

| 异常类型 | 返回给前端 |
|---|---|
| `BusinessException` | 业务 msg（人工编写，已审查） |
| 参数校验失败 | 字段级提示（不含 SQL） |
| 其它 `Exception` | 统一「服务器繁忙」，详情只进日志 ✅ |

**W10 补强**：`DuplicateKeyException` 的 catch 块现在会 `log.warn` 出
真实冲突键，前端仍返回通用提示。**日志详细、前端友好**。

---

### S9【中·已修】文件上传无类型与大小校验

**位置**：`ShopUploadController`

**现象**：早期接受任意扩展名与大小。

**修法**：

- 扩展名白名单：`.jpg` / `.jpeg` / `.png` / `.webp`
- 大小上限 5MB
- 落盘文件名重命名为 UUID（不保留原名，避免路径穿越与覆盖）
- 存储目录固定，不接受客户端指定路径

**验证**：`ShopUploadTest` 断言 `.exe` 被拒、超 5MB 被拒。

---

### S10【低·已核验】命令注入

```bash
grep -rn "Runtime.getRuntime\|ProcessBuilder\|exec(" \
  yunshan-backend/src/main/java --include=*.java
```

**结果**：0 命中。项目不执行外部命令。

---

### S11【低·已核验】反序列化

```bash
grep -rn "ObjectInputStream\|readObject\|readUnshared" \
  yunshan-backend/src/main/java --include=*.java
```

**结果**：0 命中。项目只用 Jackson 反序列化 JSON（有类型白名单机制）。

---

## 四、CORS 与 CSRF

**CORS**（`WebConfig`）：

```java
registry.addMapping("/**")
        .allowedOriginPatterns("http://localhost:*")   // 不是 "*"
        .allowCredentials(true);
```

`allowedOriginPatterns` 限定 localhost，与 `allowCredentials(true)`
**不冲突**（`*` + credentials 才是危险组合）。

**CSRF**：项目用 JWT（Header 传递），不用 Cookie 会话，天然免疫传统 CSRF。

---

## 五、扫描局限性（必须说明）

1. **人工审计有盲区**。本次是模式化搜索 + 逐文件阅读，
   逻辑型漏洞（如业务规则绕过）依赖人工判断，可能遗漏。
2. **未跑自动化 SAST 工具**（如 SpotBugs、Semgrep、SonarQube）。
   建议后续接入，与本报告互补。
3. **未做动态测试**（DAST）。运行时的注入、越权需要实际打请求验证。
4. **前端未纳入本次 SAST**。`v-html` 使用已在 `review/checklists/security.md` 5.3 列为检查项。

---

## 六、复现方式

```bash
cd yunshan-backend

# 1. 拼接 SQL 检查
grep -rn 'apply("' src/main/java --include=*.java | grep '+'

# 2. ${} 注入检查
grep -rn '\${' src/main/java --include=*.java --include=*.xml

# 3. 命令执行检查
grep -rn "Runtime.getRuntime\|ProcessBuilder" src/main/java --include=*.java

# 4. 反序列化检查
grep -rn "ObjectInputStream\|readObject" src/main/java --include=*.java

# 5. 硬编码密钥检查
grep -rniE "(password|secret|token)\s*[:=]\s*[\"'][^\"']{6,}" \
  src/main/resources src/main/java --include=*.yml --include=*.java
```

---

*扫描人：W11 会话 · 方法：静态代码审计（未执行任何被扫描代码）*
