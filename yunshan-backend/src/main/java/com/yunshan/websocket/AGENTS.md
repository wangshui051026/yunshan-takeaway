# AGENTS.md · WebSocket 推送包规约（websocket）

> 上游规约：[`../../../AGENTS.md`](../../../AGENTS.md) · [`../../yunshan-backend/AGENTS.md`](../../AGENTS.md)

---

## 一、这个包管什么

商家端「来单提醒」的实时推送。3 个文件：

| 文件 | 职责 |
|---|---|
| `OrderNotifier.java` | 业务侧唯一入口，把订单事件转成推送 |
| `ShopNotifyHandler.java` | 握手鉴权、会话管理、广播 |
| `WebSocketConfig.java` | 注册 `/ws/shop` 端点 |

**端到端链路**：`UserOrderService.pay` 成功 → `afterCommit` 回调 →
`OrderNotifier.newOrder(order)` → `ShopNotifyHandler.broadcast(payload)`
→ 商家端 `api/socket.js` 收到 `new-order` → toast + 刷列表 + 控制带闪 900ms。

---

## 二、四条硬约束

### 1. 推送必须挂在 afterCommit，不能在事务里

```java
// UserOrderService.pay
TransactionSynchronizationManager.registerSynchronization(
    new TransactionSynchronization() {
        @Override public void afterCommit() { orderNotifier.newOrder(order); }
    });
```

**为什么**：事务还没提交就推，商家端收到推送去查库会查不到这笔单；
更糟的是事务随后回滚，推了一个根本不存在的订单。
项目里 `OrderNotifier` 的调用点就是这条规则的正例。

### 2. 推送失败绝不能成为支付失败的原因

`OrderNotifier.newOrder` 整个方法体包在 try-catch 里，
失败只 `log.warn`。推送是增强项，不是主链路。

**推论**：`OrderNotifier` 不抛受检异常，也不返回状态码。

### 3. 握手鉴权按 SHOP 受众校验，令牌走 query

浏览器无法在 WebSocket 上自定义 header，所以令牌只能走
`/ws/shop?token=xxx`，由 `ShopNotifyHandler.afterConnectionEstablished` 自己校验：

```java
Claims claims = jwtTokenProvider.parse(token, Audience.SHOP);  // 注意受众
```

用户令牌 / 后台令牌都进不来。无效令牌用自定义关闭码 4001 关闭。

> 代价与边界：令牌可能出现在访问日志里。本地演示可接受；
> 上线应改成「连上后第一帧发令牌」或短期一次性 ticket。这是已知技术债。

**与 AuthInterceptor 的分工**：拦截器只覆盖 `/api/**`，
WebSocket 的鉴权完全由本包自己负责，不要指望拦截器。

### 4. 广播对同一 session 加锁，串行写

`ConcurrentHashMap` 只保证 map 本身线程安全，
不保证「多个线程同时 `sendMessage` 到同一个 session」安全（会抛
`IllegalStateException`）。所以 `broadcast` 里对同一 session 加锁。

心跳走文本 `ping/pong`：nginx 默认 60s 空闲断连，客户端 25s 发一次即可续命。

---

## 三、开发时最容易踩的两个坑

| 现象 | 原因 |
|---|---|
| `Failed connecting to ws://127.0.0.1:9421` | 那是小程序 IDE 的自动化端口，与本包无关 |
| 商家端 dev server 连不上 `/ws` | `vue.config.js` 里 `/ws` 代理必须带 `ws: true`，否则升级请求被当普通 HTTP |

---

## 四、改这个包前自查

- [ ] 推送点在 afterCommit，不在事务内
- [ ] 新增推送分支包了 try-catch，不会向上抛
- [ ] 握手校验用的是 `Audience.SHOP`
- [ ] 广播对同一 session 有串行保护
- [ ] 新增接口补 `docs/api.md` + 测试（`OrderNotifyTest` 真起端口、真握手）
