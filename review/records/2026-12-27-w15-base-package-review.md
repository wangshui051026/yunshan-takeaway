# 评审记录：W15 基础包规约与 L2 流程

- 日期：2026-12-27
- **评审层级：L2 交叉评审**（单人项目，按 `docs/L2交叉评审流程.md` 走 PR）
- 评审人：同一人，以审查者身份在 PR 的 Files changed 界面复核
- 改动范围：3 份新增包级规约 + 2 份规约索引更新 + 1 份流程定义 + 本记录
- PR：#1（`review/w15-base-package-rules` → `master`）
- 合并 commit：`268dcd6`
- 触发原因：AI 代理规约覆盖有盲区 —— `payment/` `websocket/` `common/`
  是所有业务模块的底座，却只在目录树里出现一行，没有「改之前必须读」的落点

---

## 一、加载的检查清单

- [x] `checklists/release.md` —— 提交前总闸（22 项，必过）
- [x] `checklists/backend.md` —— 改的是后端目录下的规约文件
- [ ] `checklists/frontend.md` —— 未改 Web 端
- [ ] `checklists/miniprogram.md` —— 未改小程序
- [ ] `checklists/database.md` —— 无 SQL 变更
- [ ] `checklists/security.md` —— 未改鉴权/限流代码（只在规约里描述）
- [ ] `checklists/testing.md` —— 未改测试

N/A 原因统一写在这里：本次提交**只新增/修改 Markdown 规约文档与流程定义**，
没有任何生产代码、SQL、前端、测试文件的改动。

---

## 二、结论

| 清单 | 项数 | PASS | N/A | FAIL |
|---|---|---|---|---|
| release | 22 | 22 | 0 | 0 |
| backend | 24 | 3 | 21 | 0 |

### backend 的 21 项 N/A

`backend.md` 主要检查 Java 代码分层、事务、SQL、异常、缓存、测试写法。
本次无 Java 文件改动，故 21 项 N/A；3 项 PASS 是与「文档/规约一致性」相关的：
新增规约文件列进了包级索引、路径与目录名一致、没有破坏分层描述。

---

## 三、FAIL 项与处理

（无）

---

## 四、审查者视角的三个问题

### 1. 这次改动最可能坏在哪

**规约写错比没有规约更糟** —— AI 代理会照着错的规约改代码。
所以 `common/AGENTS.md` 的「逐目录索引」是逐文件核对过的：
16 个文件、1102 行，每个文件职责与行数都对得上实际源码。

`payment/AGENTS.md` 里「回读要重试 3 次、间隔 40ms」这一条，
对照了 `UserOrderService.pay` 的 `DuplicateKeyException` 分支确认属实；
`websocket/AGENTS.md` 里「afterCommit」「Audience.SHOP」「4001 关闭码」
也都对着 `OrderNotifier` / `ShopNotifyHandler` 源码核过。

### 2. 有没有越界功能

无。本次只补规约、索引与流程文档，**不动任何生产代码**。
检查方法：`git diff --stat` 确认变更文件全是 `.md`。

### 3. 有没有绕过既有设施

无。L2 流程复用 `review/AGENTS.md` 已定义的 L1/L2/L3 三层与
PASS / N/A / FAIL 四种结论，没有另立一套评审体系。
PR 描述里的「审查者视角三个问题」是本流程新加的，
但它只是让审查更具体，不替代任何既有清单。

---

## 五、例外

（无）

---

## 六、遗留

- `security/`、`mock/`、`scheduler/` 三个包仍未有独立规约；
  它们在 `common/AGENTS.md` 的目录树与 `yunshan-backend/AGENTS.md`
  里已有描述，但按本次结论「底座包应有独立落点」，后续可补
- 三个工具型真扫描（gitleaks / SpotBugs / Dependency-Check）未跑，
  安全扫描仍是人工报告；这是已知缺口，不在本次改动范围

---

## 七、PR 与合并

- PR 编号：**#1** —— https://github.com/wangshui051026/yunshan-takeaway/pull/1
- 分支：`review/w15-base-package-rules` → `master`
- 合并方式：merge commit（保留 PR 关联，作为 L2 证据）
- 合并 commit：`268dcd6`
- 审查方式：以审查者身份在 PR 的 Files changed 界面逐文件复核，
  三个问题的回答见本记录第四节

---

*本记录是 L2 交叉评审的输出，格式见 `review/AGENTS.md` 第四节。*
