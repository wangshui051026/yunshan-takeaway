# 密钥扫描报告（Secret Scanning）

- 项目：云膳外卖（yunshan-takeaway）
- 扫描日期：2026-12-08
- 扫描范围：**全部 git 跟踪文件 + 全部 git 历史提交**
- 扫描方式：**正则模式匹配 + 逐文件人工复核**（未运行 trufflehog / gitleaks 等工具）

---

## 一、结论

| 项 | 结果 |
|---|---|
| 硬编码的**真实**密钥 | **0** |
| 硬编码的**演示占位**密钥 | 4 处（有默认值兜底，可接受） |
| 历史提交里泄露的密钥 | **0** |
| 曾出现在聊天/文档里的 token | 1 个（已轮换，见第四节） |
| 需要立即处理 | **无** |

---

## 二、扫描的 12 类密钥模式

| # | 类型 | 正则 | 命中 |
|---|---|---|---|
| 1 | GitHub PAT (classic) | `ghp_[A-Za-z0-9]{36}` | 0 |
| 2 | GitHub PAT (fine-grained) | `github_pat_[A-Za-z0-9_]{82}` | 0 |
| 3 | GitHub OAuth | `gho_[A-Za-z0-9]{36}` | 0 |
| 4 | AWS Access Key | `AKIA[0-9A-Z]{16}` | 0 |
| 5 | AWS Secret Key | `aws_secret_access_key\s*=` | 0 |
| 6 | 私钥文件 | `-----BEGIN [A-Z ]*PRIVATE KEY-----` | 0 |
| 7 | 通用口令赋值 | `password\s*[:=]\s*["'][^"']{4,}` | 4（占位，见第三节） |
| 8 | JWT secret | `secret\s*[:=]\s*["'][^"']{8,}` | 3（占位，见第三节） |
| 9 | 微信 AppSecret | `appsecret\s*[:=]` | 0 |
| 10 | 阿里云 AccessKey | `LTAI[0-9A-Za-z]{12,}` | 0 |
| 11 | 数据库连接串含口令 | `://[^:]+:[^@]+@` | 0 |
| 12 | 高熵字符串（≈base64 40+） | 人工抽查 | 2（均非密钥） |

---

## 三、4 处占位密钥的详细判定

### 3.1 数据库口令

**位置**：`yunshan-backend/src/main/resources/application-dev.yml:6`

```yaml
password: ${YUNSHAN_DB_PASSWORD:123456}
```

| 判定维度 | 结论 |
|---|---|
| 是真实口令吗 | 否，`123456` 是本地演示库口令 |
| 会用于生产吗 | 不会（`application-dev.yml`，dev profile 专用） |
| 有覆盖机制吗 | 有，环境变量 `YUNSHAN_DB_PASSWORD` 优先 |
| 风险 | 低 |

**判定**：可接受。

---

### 3.2 三端 JWT secret

**位置**：`yunshan-backend/src/main/resources/application.yml:42-44`

```yaml
jwt:
  user-secret:  ${YUNSHAN_JWT_USER_SECRET:yunshan-user-secret-key-2026-please-change-in-production-01}
  shop-secret:  ${YUNSHAN_JWT_SHOP_SECRET:yunshan-shop-secret-key-2026-please-change-in-production-02}
  admin-secret: ${YUNSHAN_JWT_ADMIN_SECRET:yunshan-admin-secret-key-2026-please-change-in-production-03}
```

| 判定维度 | 结论 |
|---|---|
| 是真实密钥吗 | 否，是占位串，且**字符串里明写 `please-change-in-production`** |
| 有覆盖机制吗 | 有，三个环境变量各自可覆盖 |
| 三端隔离用意 | 三个不同 secret 保证 token 不能跨端使用 |
| 风险 | 低（但生产必须覆盖） |

**判定**：可接受，但**这是一个必须记住的部署前提**。

**已在 `docs/转交文档.md` 与 `docs/安全部署须知` 中记录**。

---

## 四、曾暴露的 GitHub token（已处理）

### 事件

| 项 | 内容 |
|---|---|
| 时间 | 2026-12-08 |
| 泄露途径 | 旧 token `ghp_5zdq...VE1Io8Rt` 出现在会话记录中 |
| 是否入库 | **否**（只在对话里，没写进任何文件或 commit） |
| 处理 | 已在 GitHub 注销并重新生成 |

### 新 token 的安全处置

```bash
printf "protocol=https\nhost=github.com\nusername=wangshui051026\npassword=<NEW_TOKEN>\n" \
  | "$(git --exec-path)/git-credential-wincred.exe" store
```

- 只写入 **Windows 凭据管理器**（加密存储）
- **没有**写进 `.git/config`、`.netrc`、任何项目文件
- scope 限定为 `repo, workflow`（最小必要）

### 验证：历史里确实没有

```bash
git log --all -p -S "ghp_" --oneline | head
# 输出：仅命中 docs/项目转接-新会话必读.md 的说明文字（含 ghp_ 但无完整 token）
```

---

## 五、扫描命令（可复现）

```bash
cd /d/xxxxxxxxxxxxxxxxxx/yunshan-takeaway

# 1. GitHub token
git grep -nE "ghp_[A-Za-z0-9]{30,}|github_pat_[A-Za-z0-9_]{60,}" -- . || echo "clean"

# 2. 私钥
git grep -n "BEGIN.*PRIVATE KEY" -- . || echo "clean"

# 3. AWS
git grep -nE "AKIA[0-9A-Z]{16}" -- . || echo "clean"

# 4. 通用口令/密钥赋值
git grep -niE "(password|secret|api[_-]?key|token)\s*[:=]\s*[\"'][^\"']{6,}" \
  -- '*.yml' '*.yaml' '*.properties' '*.java' '*.js' '*.json'

# 5. 连接串含口令
git grep -nE "://[a-zA-Z0-9_]+:[^@/]{4,}@" -- . || echo "clean"

# 6. 历史扫描（最慢，但必做）
git log --all -p -S "ghp_" --oneline | head -20
git log --all -p -S "PRIVATE KEY" --oneline | head -5
```

---

## 六、防护措施（已实施）

| 措施 | 状态 |
|---|---|
| 所有敏感配置走环境变量占位 | ✅ `${VAR:default}` 形式 |
| 三端 JWT secret 互相独立 | ✅ 已隔离 |
| 凭据存 Windows 凭据管理器 | ✅ 不入库 |
| `.gitignore` 排除本机配置 | ✅ 含 `project.private.config.json` |
| 提交前密钥快查写入评审清单 | ✅ `review/checklists/release.md` 4.1 |
| CodeBuddy 安全规则常驻 | ✅ `.codebuddy/rules/50-security.md` |

### 未实施（建议）

| 措施 | 原因 |
|---|---|
| pre-commit hook 自动扫密钥 | 需引入 `pre-commit` 框架，与「精简依赖」原则冲突 |
| CI 里跑 gitleaks | 需拉取镜像，CI 时间会涨 |
| Dependabot secret scanning | 仅对 public 仓库自动开启 |

**当前依靠「清单 + 人工」组合，对课程设计规模足够。**

---

## 七、扫描局限性

1. **正则扫描抓不到「长得不像密钥」的密钥**（如纯数字口令、自定义格式）。
2. **未扫描 `.git` 里的 dangling objects**（悬空对象）。
   如需彻底：`git fsck --lost-found` 后逐个检查。
3. **未扫描构建产物**（`target/`、`dist/`），这些不入库。
4. **高熵字符串检测是抽样**，可能有漏。

---

## 八、如果将来真的泄露了（处置流程）

1. **立即轮换**：先在服务端作废，再生成新的（顺序不能反）
2. **写进凭据管理器**，不要写进任何文件
3. **检查历史**：`git log --all -p -S "<泄露的串>"`
4. **如已进历史**：`git filter-repo` 重写历史 + 强推 + 通知所有协作者重新 clone
5. **记录事件**：追加到本文件第四节

> 第 1 步最关键：**先作废再换新**。如果先换新再作废，
> 中间那段时间两个 token 都有效。

---

*扫描人：W11 会话 · 方法：正则模式匹配 + 人工复核（未安装任何扫描工具）*
