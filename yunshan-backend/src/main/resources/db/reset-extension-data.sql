-- 复位扩展表数据（W14）
--
-- 为什么需要这个文件：
--   reset-demo-data.cmd 里 schema.sql 是 DROP + CREATE，16 张基础表会被重建；
--   但 schema-extension.sql 用的是 CREATE TABLE IF NOT EXISTS（为了可重复执行），
--   所以 17 张扩展表的数据会**残留**。
--
-- 这个残留造成了真实故障：
--   StockOrderIntegrationTest 把菜品 1 设成 5 份并卖光 →
--   下一轮 OrderCursorPageTest 下单时被判「库存不足」→ 7 例里挂 3 例。
--   看起来像代码坏了，实际是库没复位干净。
--
-- 只清业务数据，不清配置：
--   member_level_rule（5 档等级规则）和 shop_config 是配置，清了要重新初始化；
--   dish_stock 这类是按天产生的业务数据，清掉才对。

-- 配送
DELETE FROM rider_location;
DELETE FROM delivery_task;
DELETE FROM rider;

-- 营销
DELETE FROM coupon_use_record;
DELETE FROM coupon;
DELETE FROM coupon_template;

-- 会员（保留等级规则）
DELETE FROM user_points_log;
DELETE FROM user_points;

-- 库存：必须清，否则上一轮设的限量会泄漏到下一轮
DELETE FROM stock_soldout_record;
DELETE FROM dish_stock;

-- 互动
DELETE FROM reservation;
DELETE FROM user_favorite;
DELETE FROM user_browse_history;
DELETE FROM notification;

-- 财务
DELETE FROM refund_record;
DELETE FROM daily_reconciliation;
