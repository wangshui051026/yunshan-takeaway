# .codebuddy · AI 代理配置说明

> 本目录是 CodeBuddy（以及其他支持 `.codebuddy` 约定的 AI 编码工具）的项目配置。
> 内容与根目录 [`AGENTS.md`](../AGENTS.md) 一致，只是按**加载时机**做了切分。

---

## 一、目录结构

```
.codebuddy/
├── README.md              本文件
├── rules/                 规则文件（按 globs 自动匹配加载）
│   ├── 00-project.md      always-on：项目总则 + 六条铁律
│   ├── 10-backend.md      改后端 Java 时加载
│   ├── 20-frontend.md     改两套 Web 端时加载
│   ├── 30-miniprogram.md  改小程序时加载
│   ├── 40-database.md     改 SQL / 表结构时加载
│   ├── 50-security.md     always-on：安全红线
│   ├── 60-testing.md      改测试时加载
│   └── 90-release.md      提交前总闸
└── skills/                技能文件（见第五节）
```

---

## 二、rules 的加载机制

每个 rule 文件头部有 YAML frontmatter：

```yaml
---
description: 一句话说明这份规则管什么
globs:
  - "yunshan-backend/**/*.java"
alwaysApply: false
---
```

| 字段 | 作用 |
|---|---|
| `description` | 供工具判断相关性，也是给人看的索引 |
| `globs` | 只在这些路径下的文件被编辑时加载 |
| `alwaysApply` | `true` = 每次对话都加载，不看 globs |

### 当前分配

| 文件 | alwaysApply | globs |
|---|---|---|
| `00-project.md` | **true** | — |
| `50-security.md` | **true** | — |
| `10-backend.md` | false | `yunshan-backend/**/*.java` |
| `20-frontend.md` | false | `yunshan-shop-web/src/**`、`yunshan-admin-web/src/**` |
| `30-miniprogram.md` | false | `yunshan-miniprogram/**` |
| `40-database.md` | false | `yunshan-backend/src/main/resources/db/**`、`**/mapper/**` |
| `60-testing.md` | false | `yunshan-backend/src/test/**`、`tools/**` |
| `90-release.md` | false | — （手动触发） |

**为什么只有两份 always-on**：常驻规则会占满上下文，
把「每次都必须知道」的东西（铁律 + 安全红线）放常驻，
其余按路径懒加载。实测常驻内容控制在 300 行以内体验最好。

---

## 三、和 AGENTS.md 的关系

| 文件 | 定位 | 详尽程度 |
|---|---|---|
| `AGENTS.md`（根 + 各模块） | **完整规约**，人读为主 | 详，带大量「为什么」和案例 |
| `.codebuddy/rules/*.md` | **AI 加载用**，精炼版 | 短，只留判定标准和代码片段 |

两者**不重复维护同一段文字**：rules 里放「怎么做」（检查清单、代码模式），
AGENTS.md 里放「为什么这么做」（背景、踩坑史）。

改了 AGENTS.md 的铁律，记得同步 rules；反之亦然。

---

## 四、加一条新规则

1. 判断它属于哪个现有分类，还是需要新文件
2. 命名用两位数字前缀控制加载顺序（`00` 最先生效）
3. frontmatter 必须写 `description` 和 `globs`
4. **只在你真的需要它常驻时才设 `alwaysApply: true`**
5. 在本文第二节的表格里登记

### 不要这样做

- ❌ 把所有规则塞进一个 `00-project.md`（上下文爆炸，模型会忘掉后面的）
- ❌ `globs` 写 `**/*` 却想让它只在改后端时生效
- ❌ 规则里写「建议」「可以考虑」（规则要能判定 PASS/FAIL）

---

## 五、skills

`.codebuddy/skills/` 存放项目自编的技能文件。
每个技能是一个目录，含 `SKILL.md`（带 frontmatter）+ 可选脚本/参考文档。

| 技能 | 用途 |
|---|---|
| [`verify-change`](skills/verify-change/SKILL.md) | 一次改动从验证到提交的完整流程 |
| [`trace-bug`](skills/trace-bug/SKILL.md) | 从现象追到根因的排查流程 |
| [`mp-walkthrough`](skills/mp-walkthrough/SKILL.md) | 小程序三层走查的执行手册 |

技能与规则的区别：

- **规则**：约束（不许做什么）
- **技能**：流程（一件事按什么步骤做）

---

## 六、验证配置是否生效

改完规则后：

1. 在 CodeBuddy 里打开一个 `yunshan-backend/**/*.java` 文件
2. 问它「这个项目改后端要注意什么」
3. 回答里应该出现「金额只信后端 / CAS / rollupFor」这类内容

如果没出现，检查 frontmatter 的 `globs` 是否匹配到了实际路径
（注意 Windows 路径分隔符，globs 一律用 `/`）。

---

*本文件随规则变更同步更新。*
