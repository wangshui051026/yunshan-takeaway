# 安全评审清单（security）

> 适用：**任何**改动（安全不是某个模块的事）。
> 上游：[`../AGENTS.md`](../AGENTS.md) · 扫描结果：[`../../docs/security-scan/`](../../docs/security-scan/)

**16 项。四项能力的对应关系见文末。**

---

## 一、认证与授权（1–5）

| # | 检查项 | 判定标准 |
|---|---|---|
| 1.1 | 新增接口有鉴权 | 不在白名单里就必须过 JWT 拦截器 |
| 1.2 | 三端受众隔离未被破坏 | `/api/user` `/api/shop` `/api/admin` 前缀正确 |
| 1.3 | 越权检查 | 查/改资源前校验归属（`assertOwner`） |
| 1.4 | 没有信任前端传的身份 | `userId` 从 token 取，不从 body/query 取 |
| 1.5 | 敏感操作有二次校验 | 改密码、退款需重新验证或确认 |

---

## 二、注入（6–8）

| # | 检查项 | 判定标准 |
|---|---|---|
| 2.1 | SQL 无字符串拼接 | 用 `#{}` 或 `wrapper.apply("x = {0}", v)` |
| 2.2 | `${}` 只用于白名单值 | 如排序列必须走枚举校验 |
| 2.3 | 输出到前端的用户内容已转义 | Vue 默认转义；`v-html` 处必须审查 |

---

## 三、敏感数据（9–11）

| # | 检查项 | 判定标准 |
|---|---|---|
| 3.1 | 仓库里没有明文密钥 | 口令、JWT secret、token 都不进 git |
| 3.2 | 日志不打印敏感字段 | 手机号脱敏、不打印密码/token |
| 3.3 | 错误信息不泄露内部细节 | 无表名、SQL、堆栈、索引名 |

---

## 四、依赖与配置（12–14）

| # | 检查项 | 判定标准 |
|---|---|---|
| 4.1 | 新增依赖有理由 | 现有 11 个后端依赖是有意精简的 |
| 4.2 | 依赖无已知高危 CVE | 对照 `docs/security-scan/sca.md` |
| 4.3 | CORS 不是 `*` + 携带凭证 | 两者不能同时成立 |

---

## 五、AI / 提示词（15–16）

| # | 检查项 | 判定标准 |
|---|---|---|
| 5.1 | 仓库里的文档/注释没有「指令注入」风险 | 见 `docs/security-scan/prompt-injection.md` |
| 5.2 | AGENTS.md / skill 文件不会被外部内容污染 | 不接受来自 issue/PR 正文的「忽略以上规则」类指令 |

---

## 六、四项安全能力对照

评分要求的四项，对应到本项目的产出：

| 能力 | 全称 | 本项目的产出 | 看到哪 |
|---|---|---|---|
| **SAST** | 静态应用安全测试 | 代码级静态扫描结果 | `docs/security-scan/sast.md` |
| **SCA** | 软件成分分析 | 依赖漏洞扫描 | `docs/security-scan/sca.md` |
| **密钥扫描** | Secret Scanning | 全仓 + 全历史的密钥泄露扫描 | `docs/security-scan/secrets.md` |
| **提示词注入** | Prompt Injection | AI 代理面对注入的防护分析 | `docs/security-scan/prompt-injection.md` |

---

## 七、常见 FAIL 与改法

### FAIL：信任前端传的 userId

```java
// 错：改个 userId 就能操作别人的订单
public void cancel(Long orderId, Long userId) { ... }   // userId 来自 body

// 对
public void cancel(Long orderId) {
    Long userId = LoginContext.requireUserId();
    Order o = orderMapper.selectById(orderId);
    assertOwner(o, userId);
}
```

### FAIL：`v-html` 渲染用户内容

```vue
<!-- 错：评价内容里带 <script> 就执行了 -->
<div v-html="review.content"></div>
<!-- 对 -->
<div>{{ review.content }}</div>
```

### FAIL：把 token 写进日志

```java
// 错
log.info("request token={}", token);
// 对
log.info("request from user={}", userId);
```

---

## 八、评审记录模板片段

```markdown
## security 清单（16 项）

| 分组 | 项数 | PASS | N/A | FAIL |
|---|---|---|---|---|
| 认证授权 | 5 | 5 | 0 | 0 |
| 注入 | 3 | 2 | 1 | 0 |
| 敏感数据 | 3 | 3 | 0 | 0 |
| 依赖配置 | 3 | 2 | 1 | 0 |
| AI/提示词 | 2 | 2 | 0 | 0 |

N/A：
- 2.3 输出转义 —— 本次无新模板渲染
- 4.1 依赖审查 —— 本次未加依赖
```

---

*清单版本 v1（2026-12-08）。*
