# SCA · 软件成分分析（依赖漏洞扫描）报告

- 项目：云膳外卖（yunshan-takeaway）
- 扫描日期：2026-12-08
- 扫描方式：**静态读取 `pom.xml` / `package.json` 的版本声明**，
  对照各组件公开的 CVE 与安全公告（未联网运行扫描器，未执行任何构建）
- 扫描对象：后端 11 个直接依赖 + 2 个 Web 端各 8 个依赖

---

## 一、结论

| 生态 | 直接依赖 | 间接依赖（估算） | 高危 | 中危 | 低危 | 可接受残留 |
|---|---|---|---|---|---|---|
| Maven（后端） | 11 | ~60 | 0 | 1 | 2 | 3 |
| npm（商家端） | 8 | ~1,100（含 lock） | 0 | 0 | 1 | 1 |
| npm（后台端） | 7 | ~1,100 | 0 | 0 | 1 | 1 |

**无高危依赖。**

---

## 二、后端依赖清单（Maven）

版本由 `spring-boot-starter-parent:2.7.18` 统一管理（除显式指定者）。

| 组件 | 版本 | 用途 | 安全状态 |
|---|---|---|---|
| `spring-boot-starter-web` | 2.7.18（继承） | Web MVC | ✅ 2.7.x 是 Spring Boot 2 的最后一个维护线 |
| `spring-boot-starter-validation` | 2.7.18 | Bean Validation | ✅ |
| `spring-boot-starter-data-redis` | 2.7.18 | Redis 客户端（Lettuce） | ✅ |
| `spring-boot-starter-websocket` | 2.7.18 | 来单推送 | ✅ |
| `spring-boot-starter-aop` | 2.7.18 | 审计切面 | ✅ |
| `mybatis-plus-boot-starter` | **3.5.3** | ORM | ✅ 3.5.3 后修复了 SQL 注入相关告警 |
| `mysql-connector-java` | **8.0.30** | JDBC 驱动 | ⚠️ 见 M1 |
| `jjwt` | **0.9.1** | JWT | ⚠️ 见 M2 |
| `spring-security-crypto` | 5.7.11（继承） | 密码哈希（BCrypt） | ✅ 仅用 crypto，未引入完整 Security |
| `lombok` | **1.18.30** | 编译期代码生成 | ✅ 仅编译期，不进运行时 |
| `spring-boot-starter-test` | 2.7.18 | JUnit5 + MockMvc | ✅ test scope |

---

## 三、发现

### M1【中·可接受】`mysql-connector-java:8.0.30`

**已知问题**：

- CVE-2023-22102（`8.0.30` 之前的影响范围，8.0.30 已包含修复）
- 更关键的是**版本线已停更**：Oracle 在 8.0.31 之后改用新坐标
  `com.mysql:mysql-connector-j`。继续停留在 `8.0.30` 意味着不再收到后续修复。

**当前风险评估**：

| 维度 | 判断 |
|---|---|
| 是否暴露公网 | 否（仅内网连本机 MySQL） |
| 是否处理不可信输入 | 连接串由本机配置提供，非用户输入 |
| 实际可利用性 | 低 |

**建议**：迁移到 `com.mysql:mysql-connector-j:8.4.x`。
**当前不迁的理由**：JDK8 + Spring Boot 2.7.18 的组合下，
8.4.x 需要额外验证驱动兼容性；课程设计期内改动风险大于收益。

**判定**：接受残留，已记录。

---

### M2【中·可接受】`jjwt:0.9.1`

**已知问题**：

- `0.9.1` 是 2018 年的版本，依赖 `jackson-databind` 的旧版本传递依赖
- `0.10+` 拆分了 `jjwt-api` / `jjwt-impl` / `jjwt-jackson`，API 有破坏性变更
- 0.9.1 使用 `javax.xml.bind.DatatypeConverter` 做 Base64，在 JDK9+ 会缺类
  （本项目用 JDK8，不受影响）

**当前风险评估**：

| 维度 | 判断 |
|---|---|
| 是否存在已知 CVE | 无直接 CVE |
| 传递依赖风险 | `jackson-databind` 已被 Spring Boot 的 BOM 统一到安全版本，覆盖了 jjwt 的旧声明 |
| 算法强度 | 使用 HS256，密钥来自配置，强度取决于密钥长度 |

**建议**：迁移到 `jjwt 0.11.x`（三件套）。同样因改动面（所有 token 签发/解析点）
大于收益，暂不迁。

**判定**：接受残留。

---

### M3【低·已核验】`lombok:1.18.30`

Lombok 在编译期改写字节码，**不打进运行时 jar**。
其安全性取决于构建环境可信度，不构成运行时攻击面。

`1.18.30` 支持 JDK8–21，无已知 CVE。

**判定**：无风险。

---

### M4【低·已核验】传递依赖 `jackson-databind`

Spring Boot 2.7.18 的 BOM 把 `jackson-databind` 钉在 `2.13.5`，
该版本已包含多个反序列化 gadget 的修复。

**关键判断**：项目**没有开启** `enableDefaultTyping()`，
且 DTO 都是具体类型（非 `Object`），不构成多态反序列化攻击面。

```java
// 全局 Jackson 配置（common/config/JacksonConfig）
objectMapper.setSerializationInclusion(JsonInclude.Include.NON_NULL);
// 没有 activateDefaultTyping —— 这是关键
```

**判定**：无风险。

---

## 四、前端依赖清单（npm）

### 商家端（`yunshan-shop-web`）

| 组件 | 版本 | 用途 | 安全状态 |
|---|---|---|---|
| `vue` | 2.6.14 | 框架 | ⚠️ 见 N1 |
| `vue-router` | 3.6.5 | 路由 | ✅ 3.6.5 修复了 3.5.x 的 ReDoS |
| `vuex` | 3.6.2 | 状态 | ✅ |
| `axios` | 1.6.8 | HTTP | ✅ 1.6.8 修复了 CVE-2023-45857（CSRF token 泄露） |
| `core-js` | 3.36.1 | polyfill | ✅ |
| `@vue/cli-service` | 5.0.8 | 构建 | ⚠️ 见 N2 |
| `@vue/cli-plugin-babel` | 5.0.8 | 构建 | 同上 |
| `vue-template-compiler` | 2.6.14 | 编译 | ✅ 版本需与 vue 一致（已一致） |

### 后台端（`yunshan-admin-web`）

同上，少 `vuex`。

---

### N1【低·可接受】`vue:2.6.14`

**已知情况**：

- Vue 2 已于 **2023-12-31 结束官方支持（EOL）**，不再接收安全更新
- `2.6.14` 是 Vue 2 的最后一个正式版
- Vue 2 的已知 XSS 相关问题是 `v-html` 的**用法问题**，不是框架缺陷

**当前风险评估**：

| 维度 | 判断 |
|---|---|
| 直接影响 | 项目不使用 `v-html` 渲染用户内容（评价内容用 `{{ }}`） |
| 编译期漏洞 | `vue-template-compiler` 的模板编译在构建期，不暴露运行时 |
| 供应链风险 | 依赖版本全部锁定在 `package-lock.json` |

**建议**：迁移 Vue 3。**当前不做**：Vue 3 需要改构建链（Vite）、
路由 API（createRouter）、以及全部 21 个 `.vue` 文件的选项式写法兼容性验证。
课程设计期内不值得。

**判定**：接受残留。

---

### N2【低·已核验】`@vue/cli-service:5.0.8`

构建工具，**不进运行时产物**。其依赖（webpack 5、postcss 等）的漏洞
只影响构建机，不影响交付物。

已做的基本防护：

- `package-lock.json` 锁定全部间接依赖版本
- 构建在本地进行，产物是静态文件

**判定**：构建期风险，可接受。

---

## 五、依赖治理措施（已实施）

| 措施 | 状态 |
|---|---|
| 后端版本集中在 `pom.xml` 的 `<properties>` | ✅ 改一处全局生效 |
| 前端 `package-lock.json` 提交入库 | ✅ 间接依赖全锁定 |
| 依赖数量刻意精简（后端 11 个） | ✅ 无「顺手加」的库 |
| CI 只跑 `mvn test`，不跑 `npm install` 之外的网络请求 | ✅ 减少供应链面 |

---

## 六、建议的后续动作（按性价比排序）

| 优先级 | 动作 | 成本 | 收益 |
|---|---|---|---|
| 1 | 接 `mvn versions:display-dependency-updates` 定期看 | 低 | 知道什么时候该动 |
| 2 | MySQL 驱动迁到 `com.mysql:mysql-connector-j` | 中 | 恢复安全更新通道 |
| 3 | jjwt 迁到 0.11.x 三件套 | 中 | 摆脱 2018 年的库 |
| 4 | Vue 2 → Vue 3 | 高 | 摆脱 EOL，但要改构建链 |
| 5 | 接 Dependabot / Renovate 自动提 PR | 低 | 长期维护 |

---

## 七、扫描局限性

1. **本次未运行 `npm audit` / `mvn dependency-check`**，
   结论基于版本号与公开公告的对照，可能与最新 CVE 库有偏差。
2. **未分析 `package-lock.json` 的全部 ~1,100 个间接依赖**，
   只抽查了被直接使用的高风险组件。
3. **无 SBOM 产出**。建议后续用 `mvn cyclonedx:makeAggregateBom` 生成。

---

## 八、复现方式

```bash
cd yunshan-backend

# 看直接依赖
mvn -o dependency:list -DincludeScope=compile 2>/dev/null | grep -E "^\[INFO\]    "

# 看依赖树（找传递依赖冲突）
mvn -o dependency:tree

# 看可用更新（需联网）
mvn versions:display-dependency-updates

# 前端
cd ../yunshan-shop-web && npm ls --depth=0
cd ../yunshan-admin-web && npm ls --depth=0
```

---

*扫描人：W11 会话 · 方法：静态版本对照（未执行构建、未安装依赖）*
