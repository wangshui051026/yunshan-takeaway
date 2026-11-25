# 交接点（跨会话恢复进度用）

## 当前进度

- 阶段：W0 已完成，即将进入 W1（薄片闭环）
- 更新：2026-11-25

## 已完成

1. 基线冻结（V1.2，C1–C6 已确认）。
2. 环境体检全绿：JDK 1.8.0_512 / Maven 3.8.8 / MySQL 8.0.46（root/123456，`caching_sha2_password`）/ Redis 5.0.14 PONG / Nginx 1.22.1 监听 80 / Node 22 / Git 2.55 / 8080、8081、8082 空闲 / 微信开发者工具就位。
3. 目录骨架 + `git init`。
4. 依赖版本已锁：Boot 2.7.18、MyBatis-Plus 3.5.3、jjwt 0.9.1、mysql-connector 8.0.30、spring-security-crypto（仅 BCrypt）。
5. 契约类：`Result` / `ErrorCode`（200/400/401/403/404/500/600）/ `OrderStatus`（7 态 + 转移矩阵）/ `BusinessException` / `GlobalExceptionHandler` / `MoneyUtils` / `MaskUtils` / `JwtTokenProvider`（三端独立密钥）。
6. 库表：`yunshan` 库 + 15 张表 + 演示数据（21 菜品、三分支订单、商家/后台账号口令均为 123456）。
7. 冒烟基线：`mvn test` 15 个用例全绿。

## 下一步（W1 薄片闭环）

1. 建 `dish`/`category`/`orders`/`order_detail`/`payment_record` 的 entity + mapper。
2. `UserDishController` 菜品浏览、`UserCartController` 加购物车、`UserOrderController` 提交订单（后端重算金额、幂等键）。
3. `MockPayComponent` + 支付接口（`1→2`，写 `payment_record`）。
4. `ShopOrderController` 接单/派送/完成（`2→3→4→5`，条件更新）。
5. 三端各一个最小页面；`FullLoopE2ETest` 改为真实 HTTP 闭环。
6. JWT 拦截器（三端 audience 校验）+ 越权拦截。

## 已知坑

- 系统级 `JAVA_HOME` 指向已删除的 `E:\3333\jdk17`，新终端要靠用户级变量生效；用 `终端-JDK8.cmd` 最稳。
- Redis / Nginx 都是手动启动，机器重启后必须 `scripts\start-all.cmd`。
- 端口 8082 给后台端，已在 nginx 与 package.json 中固定；改端口要三处同步（nginx / package.json / 文档）。
- `orders.idempotency_key` 与 `payment_record.idempotency_key` 是 UNIQUE，NULL 可重复，接入时不要用空串占位。
