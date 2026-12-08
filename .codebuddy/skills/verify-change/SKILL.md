---
name: verify-change
description: 一次改动从「写完了」到「可以提交」的完整验证流程。当用户说「验证一下」「跑一下测试」「能提交吗」「检查我的改动」，或在准备 commit 之前，使用本技能。覆盖后端测试、前端构建、小程序三层走查、数据复位、评审清单核对。
license: MIT
allowed-tools: Bash, Read, Grep, Glob
metadata:
  version: 1.0.0
  project: yunshan-takeaway
  estimated-time: 3-8 min
---

# verify-change · 改动验证流程

把「我改完了」变成「可以提交」的完整流程。

---

## 何时用

- 改完代码准备提交
- 用户问「能提交吗」「测试过了吗」
- 重构后想确认没弄坏什么
- CI 挂了要本地复现

---

## 第 0 步：先搞清楚改了什么

```bash
cd /d/xxxxxxxxxxxxxxxxxx/yunshan-takeaway
git status --short
git diff --stat
```

根据改动范围决定跑哪些验证：

| 改了什么 | 要跑 |
|---|---|
| 只有 `yunshan-backend/**` | 后端测试 |
| 只有前端 `src/**` | 前端构建 |
| 只有 `yunshan-miniprogram/**` | 小程序三层 |
| 只有文档 | 只需检查链接 |
| 混合 | 对应的都跑 |

**不要图省事「反正都跑一遍」**——后端测试要 45 秒，小程序走查要 2 分钟，
跑不相关的会拖慢节奏，也会让人懒得跑。

---

## 第 1 步：环境检查

```bash
export JAVA_HOME='D:\xxxxxxxxxxxxxxxxxx\jdk8'
export PATH="/d/xxxxxxxxxxxxxxxxxx/jdk8/bin:/d/xxxxxxxxxxxxxxxxxx/apache-maven-3.8.8/bin:$PATH"
java -version    # 必须是 1.8.0_512
```

如果 `java -version` 显示 9 以上，**立刻停**，后面所有结果都不可信。

确认服务在跑（后端测试需要 MySQL；小程序走查需要后端）：

```bash
netstat -ano | grep LISTENING | grep -E ":(8080|6379)\s"
```

---

## 第 2 步：后端测试（改了后端就跑）

```bash
cd yunshan-backend
mvn -o test -q 2>&1 | tail -20

grep -hE "Tests run" target/surefire-reports/*.txt | \
  awk -F'[:,]' '{t+=$2;f+=$4;e+=$6;s+=$8} END {print "Tests:",t,"Fail:",f,"Err:",e,"Skip:",s}'
```

### 判读

| 输出 | 含义 | 动作 |
|---|---|---|
| `Fail: 0 Err: 0` | 全绿 | 继续 |
| 有 Fail | 断言失败 | 看 surefire 报告 |
| 有 Err | 异常 | 看堆栈，多半是环境 |
| `Skip: N` | 有跳过 | 看是不是 `MenuCacheTest`（Redis 没起会 skip，属正常） |

### 第一次跑就红了？先复位

```bash
cd .. && cmd.exe /c "scripts\reset-demo-data.cmd"
```

上一轮测试可能没复位，脏数据会让一堆断言莫名其妙地红。

### 确认测试真的在测（可选但推荐）

改了关键逻辑时，**故意把实现改错一行**，重跑，应该红。
全绿说明那段没被覆盖。

---

## 第 3 步：前端构建（改了 Web 端就跑）

```bash
(cd yunshan-shop-web && npm run build)
(cd yunshan-admin-web && npm run build)
```

**必须 build，不能只跑 dev server。**
dev server 是热更新的，语法错误可能不报；build 会做完整编译。

### 常见失败

| 报错 | 原因 |
|---|---|
| `Module not found: Error: Can't resolve './xxx'` | 路径大小写不对（Windows 不敏感，Linux 敏感） |
| `Unexpected token` | 用了 build 不支持的语法 |
| `devServer.proxy` 相关 | 那是 dev 配置，build 不该报，检查 webpack 配置 |

---

## 第 4 步：小程序三层（改了小程序就跑）

### 4.1 数据链路（不需要 IDE）

```bash
cd /d/xxxxxxxxxxxxxxxxxx/yunshan-takeaway
PY="C:\Users\往散\.dsh\dsh-runtimes\dsh-primary-runtime\dependencies\python\python.exe"
PYTHONIOENCODING=utf-8 "$PY" tools/mp_e2e_probe.py | tail -5
```

期望：`49 项，PASS 49，FAIL 0`

### 4.2 页面渲染（需要 IDE 登录 + auto 端口）

```bash
# 先确认登录态
cd /d/xxxxxxxxxxxxxxxxxx/wxdevtools
cli.bat islogin --port 40785          # 要看到 {"login":true}

# 确认 auto 端口在（不在就开）
netstat -ano | grep ":9421"
cli.bat auto --project D:\xxxxxxxxxxxxxxxxxx\yunshan-takeaway\yunshan-miniprogram --auto-port 9421
```

```bash
cd /d/xxxxxxxxxxxxxxxxxx/yunshan-takeaway
node tools/mp_live_walk.js            # 期望 22/22
node tools/mp_order_flow.js           # 期望 25/25
```

**报 `Failed connecting to ws://127.0.0.1:9421` 时：重开 auto，不是扫码过期。**

### 4.3 看截图

两层都跑完之后，**打开 `docs/screenshots/mp-live-*.png` 和 `mp-flow-*.png` 看一眼**。
脚本只能验数据，渲染歪了它不知道。

---

## 第 5 步：数据复位（必做）

```bash
cd /d/xxxxxxxxxxxxxxxxxx/yunshan-takeaway
cmd.exe /c "scripts\reset-demo-data.cmd"
```

期望最后一行：`OK: 15 tables + demo data restored.`

**所有验证脚本都会写库**（下单、支付、评价、删菜品）。不复位，
下一轮跑测试就是脏数据。

---

## 第 6 步：核对评审清单

按改动范围加载对应清单（见 [`review/AGENTS.md`](../../review/AGENTS.md)）：

| 改动 | 清单 |
|---|---|
| 后端 Java | `review/checklists/backend.md`（24 项） |
| 前端 Vue | `review/checklists/frontend.md`（19 项） |
| 小程序 | `review/checklists/miniprogram.md`（17 项） |
| SQL / 索引 | `review/checklists/database.md`（12 项） |
| 任何改动 | `review/checklists/security.md`（16 项） |
| 有测试改动 | `review/checklists/testing.md`（14 项） |
| **全部** | `review/checklists/release.md`（11 项）**必过** |

N/A 项**必须写原因**，不写视为未检查。

---

## 第 7 步：仓库卫生

```bash
cd /d/xxxxxxxxxxxxxxxxxx/yunshan-takeaway
git status --short
git diff --cached | grep -iE "password=|ghp_|secret|BEGIN PRIVATE KEY" || echo "no secrets"
```

不该出现：

- `target/` `dist/` `node_modules/` `.mp-auto/`
- `CON`（Windows 保留设备名）
- `yunshan-miniprogram/project.private.config.json`

---

## 输出格式

跑完按这个结构汇报：

```
改了什么：<文件列表>
验证结果：
  - 后端测试：122 例，Fail 0，Err 0
  - 前端构建：shop OK / admin OK
  - 小程序：49/49 + 22/22 + 25/25
  - 数据已复位
清单核对：release 11/11 PASS；backend N/A 5 项（均为无 SQL 变更）
还剩什么：<已知未覆盖的部分>
```

**不要只说「都过了」**。要说清跑了几项、绿了几项、哪些是 N/A。

---

## 失败时怎么办

| 失败位置 | 先查 |
|---|---|
| 后端测试红 | 是否没复位？`git stash` 后跑一次看是不是本次改动导致的 |
| 前端 build 红 | 路径大小写、import 拼写 |
| 走查 `mp_e2e_probe` 红 | 后端没起？数据不干净？看输出的实际值 |
| 走查连不上 9421 | 重开 `cli.bat auto` |
| 走查断言红 | **先怀疑脚本假设错了**（字段名抄错是高频问题），再怀疑产品 |

最后一条最容易被忽略：走查脚本的第一版几乎总是「我猜的字段名」，
而产品是对的。看 `tools/AGENTS.md` 第二节的翻车记录。
