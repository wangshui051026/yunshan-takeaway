# 验证失败的排查树

> 本文件是 `verify-change` 技能 + `trace-bug` 技能的参考附件。
> 按「症状 → 最可能原因 → 怎么证明」的结构组织。

---

## 一、后端测试

### 症状：一堆测试同时红

| 可能原因 | 怎么证明 | 处理 |
|---|---|---|
| 数据没复位 | `git stash` 后重跑，仍红 → 数据问题 | `reset-demo-data.cmd` |
| MySQL 没起 | `netstat -ano \| grep :3306` | 起 MySQL 服务 |
| 上一轮测试残留订单 | 查 `SELECT COUNT(*) FROM orders` 远超 15 | 复位 |
| CI 也红 | 看 GitHub Actions 日志 | 环境差异，见第四节 |

### 症状：只有一两个测试红

**先看是不是自己改坏了**：

```bash
git stash
mvn -o test -Dtest=那个测试 -q
git stash pop
```

- stash 后**绿** → 你的改动弄坏了，看 diff
- stash 后**仍红** → 环境/数据问题

### 症状：`Tests run: N, Failures: 0` 但有 Skip

| Skip 的测试 | 原因 | 要不要管 |
|---|---|---|
| `MenuCacheTest` | Redis 没起，自动 skip | 不用，但要记得 Redis 在时它应该跑 |
| 其它 | 看 `@Disabled` 注解 | **有 `@Disabled` 就是技术债**，记下来 |

---

## 二、前端构建

### `Module not found: Can't resolve './Xxx'`

Windows 文件系统大小写不敏感，Linux 敏感。
本地 `import Xxx from './xxx'` 能跑，CI 就会红。

**证明方法**：`ls` 那个目录，看文件名实际大小写。

### `Unexpected token`

用了 build 链不支持的语法（如可选链在旧 babel preset 下）。

**证明**：看 `package.json` 的 `browserslist` 和 babel 配置。

### build 通过但运行时白屏

dev 和 build 的差异：

| 差异点 | 表现 |
|---|---|
| 路径 publicPath | 静态资源 404 |
| 环境变量 | `process.env.NODE_ENV` 分支走错 |
| 代码分割 | 懒加载 chunk 404 |

**证明**：`npm run build` 后 `npx serve dist`，用 devtools 看 Network。

---

## 三、小程序走查

### `Failed connecting to ws://127.0.0.1:9421`

**这是最高频的报错。**

| 可能原因 | 怎么证明 |
|---|---|
| auto 端口没开 | `netstat -ano \| grep :9421` 无输出 |
| auto 命令已退出 | 那个命令是前台阻塞的，shell 退了端口就没了 |
| 项目没在 auto 模式打开 | `cli.bat auto` 的日志里有 `√ auto` 吗 |

**处理**：重开

```bash
cd /d/xxxxxxxxxxxxxxxxxx/wxdevtools
cli.bat auto --project D:\...\yunshan-miniprogram --auto-port 9421
```

**不要重新扫码**——登录态是存盘的，跟 auto 端口生命周期无关。

### `islogin: false`

登录态过期了。生成二维码给人扫：

```bash
cli.bat login --port 40785 --qr-format image --qr-output D:\xxx\wx_qr.png
```

注意写出来的是 JPEG，改后缀才能预览。

### 断言红但看着产品没问题

**先怀疑脚本的假设**。历史翻车：

| 脚本以为 | 实际 |
|---|---|
| 下单传 `{addressId, remark}` | 要 `{addressBookId, items, amount, idempotencyKey, clearCart}` |
| 有 `nextCursor` 字段 | `hasMore=false` 时字段不存在 |
| 详情是扁平结构 | 是 `{order, details, statusText}` |
| 页面 data 有 `flavors` | 叫 `flavorGroups` |
| `page.screenshot()` | 在 `mp.screenshot()` |

**证明方法**：把实际收到的对象 `console.log` 出来，比对页面 js 的 `setData`。

### 脚本卡住不动

`automator.connect` 之后某个 `await` 没返回。

**常见原因**：页面在等网络请求，而后端没起。先 `curl localhost:8080/api/user/dish/menu`。

---

## 四、只在 CI 挂（本地绿）

**这一类最难，也最有价值。** 已经遇到两次：

### 案例 1：W8 游标分页

| 项 | 内容 |
|---|---|
| 症状 | 同秒订单翻页重复 |
| 根因 | `order_time` 秒精度 + JDBC `Asia/Shanghai` vs CI MySQL UTC → 时间漂移 |
| 证明 | 用 `SELECT @@session.time_zone` 对比本地与 CI |
| 修法 | 游标只用自增 id，彻底不碰时间 |

### 案例 2：W10 订单号碰撞

| 项 | 内容 |
|---|---|
| 症状 | `submitOrder` 返回 600「提交失败，请重试」 |
| 根因 | 订单号 = 秒级时间戳 + 4 位随机数，CI 一秒 59 单必撞 |
| 掩盖 | catch 只按幂等键回查，撞号时回查为空 → 误报成通用错误 |
| 证明 | 本地 16 线程并发 320 单，稳定复现 3 例 |
| 修法 | 随机数 4→6 位 + 区分冲突来源 + 换号重试 |

### 通用排查顺序

1. **先怀疑环境差异**：时区、字符集、并发度、CPU 核数、文件系统大小写
2. **再怀疑概率**：本地跑 100 次不出，不代表不会出。算一下碰撞概率
3. **最后怀疑代码逻辑**：如果是纯逻辑 bug，本地应该也能复现

### 让 CI 也复现的方法

在测试里**主动制造 CI 的条件**：

```java
// 制造「同一秒内高并发」
CountDownLatch start = new CountDownLatch(1);
for (int t = 0; t < 16; t++) { /* 线程里 start.await() 后连下 20 单 */ }
```

---

## 五、数据状态类

### 症状：`Duplicate entry '' for key 'uk_xxx'`

空串写进了唯一索引列。

**根因**：MySQL 唯一索引允许多个 NULL，只允许一个 `""`。
第二笔「没值」的记录就撞了。

**修法**：`trimToNull()`。

### 症状：改完菜品小程序看不到

菜单有 60 秒缓存。要么等，要么触发主动失效。

**证明**：`redis-cli keys 'menu:*'` 看缓存还在不在。

---

## 六、一张图记住排查顺序

```
报错
 ├─ 连接不上？ → 服务/端口没起（先查 netstat）
 ├─ 数据冲突？ → 没复位（先 reset-demo-data）
 ├─ 断言失败？
 │   ├─ 只有 CI 红 → 环境差异 or 概率问题
 │   └─ 本地也红
 │       ├─ git stash 后仍红 → 环境/数据
 │       └─ stash 后绿 → 自己的改动
 └─ 脚本自己崩？ → 脚本 bug，不是产品 bug
```
