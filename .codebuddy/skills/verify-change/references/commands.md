# 验证命令速查

> 本文件是 `verify-change` 技能的参考附件。按场景复制命令，不用记。

---

## 环境（每次新终端都要）

```bash
export JAVA_HOME='D:\xxxxxxxxxxxxxxxxxx\jdk8'
export PATH="/d/xxxxxxxxxxxxxxxxxx/jdk8/bin:/d/xxxxxxxxxxxxxxxxxx/apache-maven-3.8.8/bin:$PATH"
PY="C:\Users\往散\.dsh\dsh-runtimes\dsh-primary-runtime\dependencies\python\python.exe"
cd /d/xxxxxxxxxxxxxxxxxx/yunshan-takeaway
```

---

## 后端

```bash
# 全量测试
cd yunshan-backend && mvn -o test

# 快速汇总（不刷屏）
cd yunshan-backend && mvn -o test -q > /tmp/t.log 2>&1; echo "exit=$?"
grep -hE "Tests run" target/surefire-reports/*.txt | \
  awk -F'[:,]' '{t+=$2;f+=$4;e+=$6;s+=$8} END {print "Tests:",t,"Fail:",f,"Err:",e,"Skip:",s}'

# 单个类
mvn -o test -Dtest=OrderNumberUniqueTest

# 单个方法
mvn -o test -Dtest=OrderNumberUniqueTest#burstSubmitInSameSecondShouldNotCollide

# 只编译（比测试快，先看有没有语法错）
mvn -o compile -q

# 覆盖率报告
mvn -o test jacoco:report
# 打开：target/site/jacoco/index.html
```

---

## 前端

```bash
# 商家端
cd yunshan-shop-web && npm run build

# 后台端
cd yunshan-admin-web && npm run build

# 起 dev（日常开发）
npm run serve      # shop 8081 / admin 8082
```

`npm run build` 首次可能要装依赖：

```bash
npm install --cache ../.npm-cache
```

---

## 小程序

```bash
# 第一层：数据链路 + 静态约束（不需要 IDE）
PYTHONIOENCODING=utf-8 "$PY" tools/mp_e2e_probe.py

# 只看结论
PYTHONIOENCODING=utf-8 "$PY" tools/mp_e2e_probe.py 2>&1 | tail -3

# 第二层：模拟器翻页（需要 auto 端口）
node tools/mp_live_walk.js

# 第三层：下单闭环
node tools/mp_order_flow.js

# 看一眼截图（会列出最新几张）
ls -lt docs/screenshots/mp-live-*.png | head -3
ls -lt docs/screenshots/mp-flow-*.png | head -3
```

---

## 微信开发者工具

```bash
cd /d/xxxxxxxxxxxxxxxxxx/wxdevtools

# 查登录态
cli.bat islogin --port 40785          # {"login":true}

# 生成登录二维码（要人扫）
cli.bat login --port 40785 --qr-format image --qr-output D:\xxxxxxxxxxxxxxxxxx\wx_qr.png
# 注意：写出来的是 JPEG，改后缀 .jpg 才能预览

# 开自动化端口（命令退出端口就没了，别用会退出的方式跑）
cli.bat auto --project D:\xxxxxxxxxxxxxxxxxx\yunshan-takeaway\yunshan-miniprogram --auto-port 9421

# 确认端口
netstat -ano | grep ":9421"
```

---

## 数据复位

```bash
cd /d/xxxxxxxxxxxxxxxxxx/yunshan-takeaway
cmd.exe /c "scripts\reset-demo-data.cmd"
# 期望：OK: 15 tables + demo data restored.
```

**所有测试和走查脚本都会写库，跑完必复位。**

---

## 服务状态

```bash
# 端口
netstat -ano | grep LISTENING | grep -E ":(8080|8081|8082|6379|9421)\s"

# Java 进程
tasklist /FO CSV 2>/dev/null | grep -i java | head -3
```

---

## Redis

```bash
# 起
cd /d/xxxxxxxxxxxxxxxxxx/redis && (./redis-server.exe redis.windows.conf &)

# 探活
./redis-cli.exe ping      # PONG
```

Redis 挂了不影响主链路（30s 熔断），但 `MenuCacheTest` 会 skip。

---

## 一条命令全跑

```bash
cd /d/xxxxxxxxxxxxxxxxxx/yunshan-takeaway && \
export JAVA_HOME='D:\xxxxxxxxxxxxxxxxxx\jdk8' && \
export PATH="/d/xxxxxxxxxxxxxxxxxx/jdk8/bin:/d/xxxxxxxxxxxxxxxxxx/apache-maven-3.8.8/bin:$PATH" && \
(cd yunshan-backend && mvn -o test -q) && \
cmd.exe /c "scripts\\reset-demo-data.cmd" | tail -1 && \
echo "READY TO COMMIT"
```

---

## 退出码约定（走查脚本）

| 码 | 含义 | 处理 |
|---|---|---|
| 0 | 全 PASS | 继续 |
| 1 | 有 FAIL | 看输出 |
| 2 | 连接失败 | 端口/服务没起 |
| 3 | 脚本自身异常 | 脚本有 bug |
