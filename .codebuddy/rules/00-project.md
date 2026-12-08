---
description: 云膳外卖项目总则 —— 所有改动都适用的硬约束
globs:
  - "**/*"
alwaysApply: true
---

# 云膳外卖 · 项目总则

> 本文件是 CodeBuddy 的**always-on 规则**，每次对话都会加载。
> 详细规约在根目录 [`AGENTS.md`](../../AGENTS.md)，本文件只放**最不能忘的**。

## 项目一句话

三端外卖系统：顾客小程序点餐 → 商家端接单派送 → 后台端监管。
后端单体（Spring Boot 2.7.18 / JDK8 / MyBatis-Plus / MySQL 8 / Redis）+ 三个前端。

## 六条铁律（违反任何一条都要回退重做）

### 1. 金额只信后端

明细价从 DB 取，前端传的 `amount` **只用来做篡改检测**，不参与计算。
不一致时抛错提示刷新，不静默修正。

### 2. 状态只走 CAS

`UPDATE ... WHERE id=? AND status=期望态`，检查影响行数 == 1。
**禁止**先 `selectById` 再 `updateById`。

### 3. 幂等靠唯一索引

直接 insert + catch `DuplicateKeyException` 后回读。
**禁止**「先查有没有，没有再插」——并发下有窗口。

`orders` 有**两个**唯一键（`uk_orders_number` / `uk_orders_idem`），
catch 到冲突必须区分是哪个撞了。

### 4. 空串转 null

唯一索引列「没值」时写 `null` 不写 `""`。用 `trimToNull()`。
MySQL 允许多个 NULL，只允许一个空串。

### 5. 新接口必须同时写测试

没有测试的实现不算完成。历史两次教训：
W8 换了 `LIMIT 200` 但 107 个测试一个都没红；W10 订单号零覆盖导致 CI 挂。

### 6. 测试会写库，跑完复位

```bash
cmd.exe /c "scripts\reset-demo-data.cmd"
```

忘了复位，下一轮测试读到脏数据，表现为一堆莫名其妙的断言失败。

---

## 环境（必须）

```bash
export JAVA_HOME='D:\xxxxxxxxxxxxxxxxxx\jdk8'
export PATH="/d/xxxxxxxxxxxxxxxxxx/jdk8/bin:/d/xxxxxxxxxxxxxxxxxx/apache-maven-3.8.8/bin:$PATH"
```

- **JDK 必须是 8**，写 9+ 语法编译不过
- MySQL：root/123456，库 `yunshan`
- Redis 需手动起，停机不影响主链路（30s 熔断）

---

## 提交规范

```
<type>(<scope>): <一句话说清做了什么>

<为什么这么改。修 bug 写根因；做取舍写放弃了什么>
```

`type`: feat / fix / refactor / test / docs / chore
`scope`: order / dish / setmeal / review / admin / mp / ci / docs

**禁止** `update` / `fix bug` / `修改` 这类无信息量 message。

---

## 不要做

- 没跑测试就声称「已完成」——说完成 = 有 `mvn test` 输出为证
- 为了让测试过而改测试期望值（要改必须在 commit message 说明理由）
- 给生产加「清缓存」接口方便测试（用反射清）
- 引入新的重量级依赖（现有 11 个是有意精简的）
- `git add -f CON`（Windows 保留设备名，会让 `git add -A` fatal）

---

## 按需加载

改哪个模块，先读那个模块的 `AGENTS.md`：

| 模块 | 规约 |
|---|---|
| 后端 | `yunshan-backend/AGENTS.md` |
| 商家端 | `yunshan-shop-web/AGENTS.md` |
| 后台端 | `yunshan-admin-web/AGENTS.md` |
| 小程序 | `yunshan-miniprogram/AGENTS.md` |
| 工具脚本 | `tools/AGENTS.md` |
| 工程评审 | `review/AGENTS.md` |
