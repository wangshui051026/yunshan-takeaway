---
description: 提交前总闸 —— 无论改了什么都要过
globs:
  - "**/*"
alwaysApply: false
---

# 提交前总闸

**全 PASS 才能提交。** 逐条跑，不跳。

## 1. 后端

```bash
export JAVA_HOME='D:\xxxxxxxxxxxxxxxxxx\jdk8'
export PATH="/d/xxxxxxxxxxxxxxxxxx/jdk8/bin:/d/xxxxxxxxxxxxxxxxxx/apache-maven-3.8.8/bin:$PATH"
cd yunshan-backend
mvn -o test -q
grep -hE "Tests run" target/surefire-reports/*.txt | \
  awk -F'[:,]' '{t+=$2;f+=$4;e+=$6} END {print "Tests:",t,"Fail:",f,"Err:",e; exit (f+e>0)}'
```

必须看到 `Fail: 0 Err: 0`。

## 2. 前端（改了 Web 端才跑）

```bash
(cd yunshan-shop-web && npm run build)
(cd yunshan-admin-web && npm run build)
```

**必须 build 不能只跑 dev server** —— dev server 热更新会漏掉语法错误。

## 3. 小程序（改了小程序才跑）

```bash
PY="C:\Users\往散\.dsh\dsh-runtimes\dsh-primary-runtime\dependencies\python\python.exe"
PYTHONIOENCODING=utf-8 "$PY" tools/mp_e2e_probe.py | tail -3
# 界面改动还要：
node tools/mp_live_walk.js
```

## 4. 数据复位

```bash
cd /d/xxxxxxxxxxxxxxxxxx/yunshan-takeaway
cmd.exe /c "scripts\reset-demo-data.cmd"
```

必须看到 `OK: 15 tables`。

## 5. 密钥快查

```bash
git diff --cached | grep -iE "password=|ghp_|secret|BEGIN PRIVATE KEY|api[_-]?key" || echo "clean"
```

## 6. 仓库干净

```bash
git status --short
```

不该出现：`target/`、`dist/`、`node_modules/`、`.mp-auto/`、`CON`。

## 7. commit message

```
<type>(<scope>): <说清做了什么>

<为什么>
```

✅ `fix(order): 订单号同秒碰撞导致偶发 600，加撞号重试与来源区分`
❌ `update` / `fix bug` / `修改`

## 8. 文档同步

新增接口 → 补 `docs/api.md`。
行为规则变了 → 补 `docs/转交文档.md`。
踩了新坑 → 补 `.ai-memory/handoff.md` 和对应 checklist。

---

## 快速版（一条命令）

```bash
cd /d/xxxxxxxxxxxxxxxxxx/yunshan-takeaway && \
export JAVA_HOME='D:\xxxxxxxxxxxxxxxxxx\jdk8' && \
export PATH="/d/xxxxxxxxxxxxxxxxxx/jdk8/bin:/d/xxxxxxxxxxxxxxxxxx/apache-maven-3.8.8/bin:$PATH" && \
(cd yunshan-backend && mvn -o test -q) && \
cmd.exe /c "scripts\\reset-demo-data.cmd" | tail -1 && \
git status --short | head -5 && echo "READY"
```
