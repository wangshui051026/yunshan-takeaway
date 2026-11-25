# 交接点（跨会话恢复进度用）

## 当前进度

- 阶段：W0 完成；W1 后端闭环完成，**剩三端最小页面**
- 更新：2026-11-25 深夜
- 最近提交：`4a4a709 feat(w1): 后端闭环打通`

## 已完成

### W0（基线）
1. 环境体检 12/12 全绿（JDK8 / Maven3.8.8 / MySQL8.0.46 / Redis / Nginx80 / Node / Git / 端口）。
2. monorepo 骨架 + git 基线；依赖版本锁死（无 latest/*）。
3. 契约：Result / ErrorCode / OrderStatus(7 态矩阵) / BusinessException / 全局异常 / MoneyUtils / MaskUtils / JwtTokenProvider。
4. 15 张表 + 演示数据（21 菜品、三分支订单、账号 123456）。

### W1 后端（2026-11-25 完成）
5. 数据层：10 个 entity + mapper；`OrderMapper` 内置 CAS 方法（paySuccess / cancelUnpaid / accept / rejectAndRefund / deliver / complete / selectTimeoutUnpaidIds）。
6. mock 三组件：`MockPayComponent`（失败率读 `shop_config.pay.mock.fail.rate`）、`MockSmsComponent`（固定 1234）、`MockLocationComponent`。
7. 接口：`/api/user/{auth,dish,cart,order}`、`/api/shop/{auth,order}` 共 18 个端点，清单见 `docs/api.md`。
8. 鉴权：`AuthInterceptor` 按路径前缀判 audience，三端独立密钥，串端 401。
9. 定时任务：`OrderTimeoutTask` 每 60s 扫超时未支付订单（BR-01），逐单 try/catch。
10. 测试：21 个用例全绿；并发 20 轮实测「支付胜 2 / 取消胜 18」，异常数据 0 条。

## 下一步（W1 收尾：三端最小页面）

1. **商家端**（优先，能立刻看到闭环）：`yunshan-shop-web` 用 vue-cli 脚手架 + Element UI，页面：登录 → 订单列表（按状态 tab）→ 接单/派送/完成按钮，轮询或手刷即可。
2. **小程序**：`yunshan-miniprogram` 三页（菜单、购物车、订单详情），`wx.request` 带 token。
3. **后台端**：先只放登录页壳，W4 再补功能。
4. 联调：Nginx `/shop` `/admin` 反代已就绪，跨域已在 `WebMvcConfig` 放开 8081/8082。

## 常用命令

```bash
# 后端
export JAVA_HOME=D:/xxxxxxxxxxxxxxxxxx/jdk8
export PATH=$JAVA_HOME/bin:D:/xxxxxxxxxxxxxxxxxx/apache-maven-3.8.8/bin:$PATH
cd D:/xxxxxxxxxxxxxxxxxx/yunshan-takeaway/yunshan-backend
mvn spring-boot:run          # 8080
mvn test                     # 21 用例

# 演示库复位（测试会污染数据）
scripts\reset-demo-data.cmd
```

## 已知坑

- 系统级 `JAVA_HOME` 指向已删除的 `E:\3333\jdk17`，靠用户级变量生效；用 `终端-JDK8.cmd` 最稳。
- Redis / Nginx 手动启动（`scripts\start-all.cmd`），机器重启后必须重拉。
- Nginx 必须用项目 conf 启动（`-p nginx/ -c nginx/nginx.conf`），否则 `/api` 反代与 `/images` 不生效；`nginx/temp`、`nginx/logs` 目录缺了会 emerg 退出。
- `orders.idempotency_key`、`payment_record.order_id`、`payment_record.pay_no` 均为唯一索引；空串会互相冲突，代码里已把空串转 null。
- 并发支付时第二个线程可能因 RR 快照读不到已提交流水而抛"支付失败"，属预期（前端表现=重试即可），测试只断言不产生第二条流水。
- 沙箱禁 `sc.exe` / `reg.exe` / `WMIC.exe`，查服务用 `netstat` / `tasklist`。
