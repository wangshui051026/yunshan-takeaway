# 发布前总闸（release）

> **无论改了什么，提交前必过这一份。**
> 上游：[`../AGENTS.md`](../AGENTS.md)

**11 项。全 PASS 才能合并到 master。**

---

## 一、代码（1–3）

| # | 检查项 | 命令 / 判定 |
|---|---|---|
| 1.1 | 后端编译通过 | `mvn -o compile` 无 ERROR |
| 1.2 | 后端全量测试绿 | `mvn -o test` → `Failures: 0, Errors: 0` |
| 1.3 | 前端构建通过 | `npm run build`（两个 Web 端都要，**不只看 dev server**） |

> 1.3 的坑：dev server 是热更新的，语法错误可能不报；
> `build` 会做完整编译，能抓到。

---

## 二、数据（4–5）

| # | 检查项 | 命令 / 判定 |
|---|---|---|
| 2.1 | 测试后已复位 | `cmd.exe /c "scripts\reset-demo-data.cmd"` 输出 `OK: 15 tables` |
| 2.2 | 改了表结构就重建过库 | `schema.sql` + `demo_data.sql` 都跑过 |

---

## 三、小程序（6–7）

| # | 检查项 | 命令 / 判定 |
|---|---|---|
| 3.1 | 数据链路走查绿 | `python tools/mp_e2e_probe.py` → 49/49 |
| 3.2 | 界面改动跑过模拟器走查 | `node tools/mp_live_walk.js` → 22/22 |

只改后端时可标 N/A，但要在记录里写原因。

---

## 四、安全（8）

| # | 检查项 | 命令 / 判定 |
|---|---|---|
| 4.1 | 没引入新的明文密钥 | `git diff` 里没有 `password=` / `ghp_` / `secret` 等 |

完整扫描见 [`docs/security-scan/`](../../docs/security-scan/)，本项只做提交前快速核对。

---

## 五、仓库（9–10）

| # | 检查项 | 命令 / 判定 |
|---|---|---|
| 5.1 | 没有误提交产物 | `git status` 里没有 `target/` `dist/` `node_modules/` `.mp-auto/` |
| 5.2 | commit message 符合规范 | `<type>(<scope>): <说清做了什么>` + 正文写为什么 |

```
✅ fix(order): 订单号同秒碰撞导致偶发 600，加撞号重试与来源区分
❌ update
❌ fix bug
❌ 修改
```

---

## 六、文档（11）

| # | 检查项 | 判定 |
|---|---|---|
| 6.1 | 改动影响接口/规则时，`docs/api.md` 或 `review` 已同步 | 新增接口必须补一行 |

---

## 七、发布前的额外三步（演示/交付时）

单人项目可以只过上面 11 项；要交作业/答辩时再加这三步：

1. **从零跑一遍**：清库 → 建表 → 灌数据 → 起三端 → 走一遍主流程
2. **看一眼工作区**：`git status` 干净，`git log` 里每条 message 都能读懂
3. **确认文档索引可点**：`AGENTS.md` 里所有相对链接都指向存在的文件

---

## 八、一键自查脚本（可复制执行）

```bash
set -e
cd /d/xxxxxxxxxxxxxxxxxx/yunshan-takeaway

echo "=== 1. 后端编译 + 测试 ==="
export JAVA_HOME='D:\xxxxxxxxxxxxxxxxxx\jdk8'
export PATH="/d/xxxxxxxxxxxxxxxxxx/jdk8/bin:/d/xxxxxxxxxxxxxxxxxx/apache-maven-3.8.8/bin:$PATH"
cd yunshan-backend
mvn -o test -q
grep -hE "Tests run" target/surefire-reports/*.txt | \
  awk -F'[:,]' '{t+=$2;f+=$4;e+=$6} END {print "Tests:",t,"Fail:",f,"Err:",e; exit (f+e>0)}'
cd ..

echo "=== 2. 前端构建 ==="
(cd yunshan-shop-web && npm run build > /dev/null && echo "shop-web OK")
(cd yunshan-admin-web && npm run build > /dev/null && echo "admin-web OK")

echo "=== 3. 小程序数据链路 ==="
PY="C:\Users\往散\.dsh\dsh-runtimes\dsh-primary-runtime\dependencies\python\python.exe"
PYTHONIOENCODING=utf-8 "$PY" tools/mp_e2e_probe.py | tail -3

echo "=== 4. 复位 ==="
cmd.exe /c "scripts\\reset-demo-data.cmd" | tail -1

echo "=== 5. 仓库干净 ==="
git status --short | head -5
echo "=== ALL DONE ==="
```

---

## 九、评审记录模板

```markdown
# release 评审：<版本或日期>

| # | 项 | 结果 |
|---|---|---|
| 1.1 | 后端编译 | PASS |
| 1.2 | 后端测试 | PASS（122 例，0 失败） |
| 1.3 | 前端构建 | PASS（shop 8.2s / admin 6.1s） |
| 2.1 | 数据复位 | PASS |
| 2.2 | 表结构 | N/A（无 DDL 变更） |
| 3.1 | 小程序数据链路 | PASS（49/49） |
| 3.2 | 小程序渲染 | PASS（22/22） |
| 4.1 | 密钥扫描 | PASS |
| 5.1 | 无产物 | PASS |
| 5.2 | commit message | PASS |
| 6.1 | 文档同步 | PASS |

结论：可以合并 / 可以演示
```

---

*清单版本 v1（2026-12-08）。*
