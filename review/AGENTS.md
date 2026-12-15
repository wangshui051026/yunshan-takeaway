# AGENTS.md · 工程评审规范入口（review）

> 上游规约：[`../AGENTS.md`](../AGENTS.md)。
>
> 本目录是**评审规范本体**，不是评审记录。评审记录放 `review/records/`。

---

## 一、这个目录怎么用

评审规范按**维度拆成 8 个文件，共 153 项**，不要求一次全读。
按你正在改的东西，只加载相关的那份：

| 你在改什么 | 加载这个 | 检查项数 |
|---|---|---|
| 后端 Java（Service/Mapper/事务） | [`checklists/backend.md`](checklists/backend.md) | 24 |
| 前端 Vue（商家/后台/H5） | [`checklists/frontend.md`](checklists/frontend.md) | 19 |
| 小程序 | [`checklists/miniprogram.md`](checklists/miniprogram.md) | 17 |
| SQL / 建表 / 索引 | [`checklists/database.md`](checklists/database.md) | 12 |
| 安全相关 | [`checklists/security.md`](checklists/security.md) | 16 |
| 测试 | [`checklists/testing.md`](checklists/testing.md) | 14 |
| **扩展模块**（券/积分/库存/配送/预约/财务） | [`checklists/extended.md`](checklists/extended.md) | 29 |
| 提交前总闸 | [`checklists/release.md`](checklists/release.md) | 22 |

**最终提交前，无论改了什么，都要过一遍 `release.md`。**

---

## 二、评审的三个层级

| 层级 | 什么时候 | 谁做 | 输出 |
|---|---|---|---|
| **L1 自查** | 每次提交前 | 改代码的人 | 按 checklist 打勾 |
| **L2 交叉评审** | 合并到 master 前 | 另一位开发 / AI 代理 | `review/records/YYYY-MM-DD-<主题>.md` |
| **L3 发布评审** | 演示 / 交付前 | 全员 | `review/records/release-YYYY-MM-DD.md` |

单人项目时 L1 和 L2 由同一人做，但**必须分两次**：
写完立刻自查容易「看出自己想看的」，隔一段时间或换个角度再看。

---

## 三、评审的判定规则

### 每条检查项的三种结论

| 结论 | 含义 | 处理 |
|---|---|---|
| **PASS** | 符合规范 | 打勾 |
| **N/A** | 本次改动不涉及 | 打勾并写原因（见下） |
| **FAIL** | 不符合 | **必须修**，或者走下面的例外流程 |

### N/A 必须写原因

```
❌ 数据库检查 3. 索引覆盖  —— N/A
✅ 数据库检查 3. 索引覆盖  —— N/A（本次只改了 VO 字段，无 SQL 变更）
```

不写原因的 N/A 视为未检查。

### 例外流程（确实做不到的规范）

允许「知道规范但这次不做」，但必须：

1. 在评审记录里写清 **哪一条 / 为什么做不到 / 风险是什么**
2. 在代码里留 `// REVIEW-EXCEPTION: <原因>` 注释
3. 在 `review/records/` 里建一条待办

**不允许**默默跳过。规范的价值不在于「从没被违反」，
而在于「违反的时候有人知道」。

---

## 四、评审记录怎么写

文件名：`review/records/YYYY-MM-DD-<主题>.md`

```markdown
# 评审记录：<主题>

- 日期：2026-12-08
- 评审人：<名字>
- 改动范围：<文件列表或模块>
- commit：<hash>

## 一、加载的检查清单

- [x] backend.md（改了 UserOrderService）
- [x] testing.md（新增了测试）
- [ ] frontend.md —— 本次没碰前端

## 二、结论

| 清单 | 项数 | PASS | N/A | FAIL |
|---|---|---|---|---|
| backend | 24 | 22 | 2 | 0 |
| testing | 14 | 13 | 1 | 0 |

## 三、FAIL 项与处理

（无）

## 四、N/A 项及原因

- backend 3.2 事务隔离级别 —— N/A（本次只加只读查询）

## 五、例外

（无）

## 六、遗留

- 订单号生成的随机数位数偏保守，未来并发再上一个量级时考虑雪花 ID
```

---

## 五、评审不看什么

评审**不替代测试**。评审看不出来的东西：

- 并发下的竞态（要靠并发测试）
- 特定环境的差异（要靠 CI 跑不同环境）
- 概率性 bug（要靠压力/并发）

评审能看出来的：

- 分层是否被破坏
- 是否绕过了既有设施（如直接调 redisTemplate）
- 错误信息是否泄露内部细节
- 是否重复实现了已有的工具方法
- 有没有「顺手加」的越界功能

**两者都要有，谁也替不了谁。**

---

## 六、规范的维护

- 新增一类问题（踩了新坑）→ 在对应 checklist 里加一条
- 某条检查项连续 10 次都是 N/A → 考虑删掉或移到更专门的清单
- 规范本身写错了（要求了做不到的事）→ 改规范，不要绕过

### 当前版本

| 版本 | 日期 | 变更 |
|---|---|---|
| v1 | 2026-12-08 | 建立 7 份清单，共 113 项 |
| v2 | 2026-12-10 | 新增 `extended.md`（扩展模块 28 项），共 8 份 141 项。理由：W12 的六个模块失效模式集中在并发扣减/幂等/口径三类，通用清单问得不够细 |
| v3 | 2026-12-15 | 清单补到 153 项（extended 29 / release 22）后同步总数 |

---

*改动本文需与 `../AGENTS.md` 一致。*
