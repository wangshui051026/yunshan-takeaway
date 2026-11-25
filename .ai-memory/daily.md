# 动作日志

## 2026-11-25 · W0 开工准备（环境体检 → 骨架 → 版本 → 契约 → 建表 → 冒烟）

- 读完 6 份基线文档，确认「第一步 = 环境体检」这一口径来自 项目启动方案 V1.2 附录与方案评审版 §五。
- 环境体检：JDK8 / Maven3.8.8 / MySQL8.0.46 / Redis PONG / Nginx 80 端口成功监听 / Node22 / Git2.55 / 端口 8080-8082 空闲 / 微信开发者工具就位。MySQL 口令由用户提供后登录成功。
- 建 `D:\xxxxxxxxxxxxxxxxxx\yunshan-takeaway` monorepo 骨架（后端 + 三端 + scripts/docs/nginx/.ai-memory）。
- `pom.xml` 锁 Spring Boot 2.7.18、MyBatis-Plus 3.5.3、jjwt 0.9.1、mysql-connector 8.0.30；新增 `spring-security-crypto` 仅用于 BCrypt。
- 配置 `~/.m2/settings.xml` 走阿里云镜像，首次编译 34s（直连 Central 需 5.6s/请求）。
- 契约类 8 个：Result、ErrorCode、OrderStatus（含转移矩阵）、BusinessException、GlobalExceptionHandler、MoneyUtils、MaskUtils、JwtTokenProvider + Audience + PasswordConfig。
- `schema.sql` 15 张表执行成功；`demo_data.sql` 导入 21 菜品 + 3 分支订单 + 2 账号（BCrypt 口令 123456）。
- `mvn test`：15 个用例全绿（上下文、15 表、DECIMAL 金额、三分支数据、7 态矩阵、Result 契约、BCrypt 口令）。

结论：W0 出口达成，可进 W1 薄片闭环。
