# 基线确认单（唯一口径）

> 来源：项目启动方案 V1.2（冻结）§1.3 / §2.3 / §3.2；research.md V1.2。
> 本文件是后续所有工作的唯一口径，改它需要显式评估并留痕。

## 一句话定义

云膳在线外卖点餐平台：单人、8 周、纯本地模拟，Spring Boot 2.7 + Vue2 + MySQL8 + Redis + 微信小程序，跑通「下单 → 支付 → 接单 → 派送 → 完成」。

## C1–C6（已冻结）

- C1 项目名统一「云膳 / YunShan」
- C2 表名保留 `user`，SQL 一律反引号转义
- C3 包结构：`com.yunshan.{user,shop,admin,payment,common,security,mock,...}.{controller,service,mapper,entity,dto,vo}`
- C4 三端分目录，共用一个后端
- C5 Redis 读失败降级直读 DB，写失败仅记日志
- C6 演示数据固化小集合（≈20 菜品），压测数据分离

## 16 张表

`user` `address_book` `shopping_cart` / `employee` `category` `dish` `dish_flavor` `setmeal` `setmeal_dish` `shop_config` / `orders` `order_detail` / `payment_record` / `operation_log` `admin` / `dish_review`

归属：`dish` 系由 shop 独占写入，user 端只读。字符集 utf8mb4，金额 DECIMAL(10,2)。

## 7 态矩阵

1 待付款 / 2 待接单 / 3 已接单 / 4 派送中 / 5 已完成 / 6 已取消 / 7 已退款。
所有流转条件更新 `WHERE id=? AND status=期望态`，禁止跳级与回退。

| 当前 | 触发 | 目标 |
|---|---|---|
| 1 | 支付成功 | 2 |
| 1 | 超时 15min / 顾客取消 | 6 |
| 2 | 商家接单 | 3 |
| 2 | 商家拒单 | 7 |
| 3 | 商家派送 | 4 |
| 4 | 确认送达 | 5 |
| 2/3/4 | 顾客取消（已支付） | 7 |

## 红线

零真实第三方（`mock/`）｜金额定点小数（无 float/double）｜状态单向流转｜幂等（幂等键 + 前置状态）｜三端账号隔离（三套 audience + 独立密钥）｜图片本地存储（`shop_config` + Nginx `/images`）｜数据脱敏｜不复制参考项目｜依赖版本锁定（无 latest/*）。
