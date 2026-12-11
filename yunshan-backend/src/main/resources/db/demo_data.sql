-- =====================================================================
-- 云膳外卖 · 演示数据（C6：固化小集合，20+ 菜品，覆盖三分支订单）
-- 前置：先执行 schema.sql
-- 用法：mysql -uroot -p --default-character-set=utf8mb4 yunshan < demo_data.sql
-- 账号口令统一为 123456（BCrypt 密文，见 employee/admin）
-- =====================================================================

USE `yunshan`;
SET NAMES utf8mb4;

-- ---------------------------------------------------------------------
-- 店铺参数（图片走本地存储 + Nginx /images）
-- ---------------------------------------------------------------------
INSERT INTO `shop_config` (`id`, `config_key`, `config_value`, `remark`) VALUES
(1, 'shop.name', '云膳小馆', '店铺名称'),
(2, 'shop.notice', '本店为课程设计演示店，支付与短信均为本地模拟', '店铺公告'),
(3, 'image.upload.dir', 'D:/xxxxxxxxxxxxxxxxxx/yunshan-takeaway/uploads', '图片本地存储目录'),
(4, 'image.base.url', '/images', 'Nginx 静态图片访问前缀'),
(5, 'order.timeout.minutes', '15', '待付款超时取消分钟数'),
(6, 'pay.mock.fail.rate', '0', '模拟支付失败概率 0~1，用于演示失败分支'),
(7, 'order.auto.accept', '0', '1=自动接单（压测/演示用），0=人工接单');

-- ---------------------------------------------------------------------
-- 分类：1-6 菜品分类，7 套餐分类
-- ---------------------------------------------------------------------
INSERT INTO `category` (`id`, `type`, `name`, `sort`, `status`) VALUES
(1, 1, '本店热销', 1, 1),
(2, 1, '招牌荤菜', 2, 1),
(3, 1, '清爽素菜', 3, 1),
(4, 1, '例汤', 4, 1),
(5, 1, '主食', 5, 1),
(6, 1, '饮品', 6, 1),
(7, 2, '超值套餐', 7, 1);

-- ---------------------------------------------------------------------
-- 菜品 21 道
-- ---------------------------------------------------------------------
INSERT INTO `dish` (`id`, `name`, `category_id`, `price`, `image`, `description`, `status`, `sort`) VALUES
(1,  '宫保鸡丁',   1, 28.00, '/images/dish/gongbao.jpg',   '花生米脆，微辣回甜', 1, 1),
(2,  '麻婆豆腐',   1, 18.00, '/images/dish/mapo.jpg',     '麻辣鲜香，嫩豆腐',   1, 2),
(3,  '水煮肉片',   1, 38.00, '/images/dish/shuizhu.jpg',  '厚切里脊，红油滚烫', 1, 3),
(4,  '鱼香肉丝',   1, 26.00, '/images/dish/yuxiang.jpg',  '酸甜微辣，下饭首选', 1, 4),
(5,  '红烧肉',     2, 42.00, '/images/dish/hongshao.jpg', '慢炖两小时，肥而不腻', 1, 1),
(6,  '糖醋排骨',   2, 45.00, '/images/dish/tangcu.jpg',   '外酥里嫩，酸甜适口', 1, 2),
(7,  '干锅花菜',   2, 24.00, '/images/dish/huacai.jpg',   '腊肉同炒，锅气足',   1, 3),
(8,  '清炒时蔬',   3, 12.00, '/images/dish/shishu.jpg',   '当日鲜蔬，少油清炒', 1, 1),
(9,  '蒜蓉西兰花', 3, 16.00, '/images/dish/xilanhua.jpg', '蒜香浓郁，脆嫩',     1, 2),
(10, '手撕包菜',   3, 14.00, '/images/dish/baocai.jpg',   '干辣椒炝炒，爽脆',   1, 3),
(11, '番茄蛋汤',   4, 10.00, '/images/dish/fanqie.jpg',   '家常味道，开胃',     1, 1),
(12, '冬瓜排骨汤', 4, 22.00, '/images/dish/donggua.jpg',  '清甜解腻，炖足一小时', 1, 2),
(13, '紫菜蛋花汤', 4,  8.00, '/images/dish/zicai.jpg',    '清淡爽口',           1, 3),
(14, '米饭',       5,  2.00, '/images/dish/mifan.jpg',    '东北珍珠米',         1, 1),
(15, '蛋炒饭',     5, 15.00, '/images/dish/chaofan.jpg',  '粒粒分明，配火腿丁', 1, 2),
(16, '手工面',     5, 12.00, '/images/dish/mian.jpg',     '现擀面条，骨汤打底', 1, 3),
(17, '酸梅汤',     6,  6.00, '/images/dish/suanmei.jpg',  '冰镇解辣',           1, 1),
(18, '柠檬水',     6,  5.00, '/images/dish/ningmeng.jpg', '鲜柠檬现泡',         1, 2),
(19, '可乐',       6,  4.00, '/images/dish/kele.jpg',     '冰镇罐装',           1, 3),
(20, '冰红茶',     6,  4.00, '/images/dish/binghongcha.jpg', '冰镇瓶装',        1, 4),
(21, '豆浆',       6,  3.00, '/images/dish/doujiang.jpg', '现磨无糖',           1, 5);

-- ---------------------------------------------------------------------
-- 口味：辣度 / 忌口（JSON 数组字符串）
-- ---------------------------------------------------------------------
INSERT INTO `dish_flavor` (`dish_id`, `name`, `value`) VALUES
(1, '辣度', '["不辣","微辣","中辣","重辣"]'),
(2, '辣度', '["微辣","中辣","重辣"]'),
(3, '辣度', '["微辣","中辣","重辣"]'),
(3, '忌口', '["不要香菜","不要葱","免蒜"]'),
(5, '忌口', '["少糖","不要葱"]'),
(16, '主食选择', '["细面","宽面","刀削面"]');

-- ---------------------------------------------------------------------
-- 套餐
-- ---------------------------------------------------------------------
INSERT INTO `setmeal` (`id`, `name`, `category_id`, `price`, `image`, `description`, `status`) VALUES
(1, '单人工作餐', 7, 32.00, '/images/setmeal/work.jpg', '宫保鸡丁 + 米饭 + 紫菜蛋花汤', 1),
(2, '双人套餐',   7, 56.00, '/images/setmeal/double.jpg', '红烧肉 + 清炒时蔬 + 2 份米饭 + 酸梅汤', 1);

INSERT INTO `setmeal_dish` (`setmeal_id`, `dish_id`, `name`, `price`, `copies`) VALUES
(1, 1,  '宫保鸡丁',   28.00, 1),
(1, 14, '米饭',        2.00, 1),
(1, 13, '紫菜蛋花汤',  8.00, 1),
(2, 5,  '红烧肉',     42.00, 1),
(2, 8,  '清炒时蔬',   12.00, 1),
(2, 14, '米饭',        2.00, 2),
(2, 17, '酸梅汤',      6.00, 1);

-- ---------------------------------------------------------------------
-- 账号：商家 + 后台 + 顾客（口令均为 123456）
-- ---------------------------------------------------------------------
INSERT INTO `employee` (`id`, `username`, `password`, `name`, `phone`, `status`) VALUES
(1, 'shop01', '$2a$10$NbC1i95vrJaEi.OY/e7uCuJndgr6xrfzNnGJ5/pgHdGMyeOowCshS', '张店长', '13900001111', 1);

INSERT INTO `admin` (`id`, `username`, `password`, `name`, `phone`, `role`, `status`) VALUES
(1, 'admin', '$2a$10$NbC1i95vrJaEi.OY/e7uCuJndgr6xrfzNnGJ5/pgHdGMyeOowCshS', '系统管理员', '13900002222', 1, 1);

INSERT INTO `user` (`id`, `openid`, `nickname`, `phone`, `gender`, `status`) VALUES
(1, 'mock_openid_0001', '李小雨', '13800138000', 2, 1),
(2, 'mock_openid_0002', '王大山', '13800138001', 1, 1);

INSERT INTO `address_book` (`id`, `user_id`, `consignee`, `phone`, `province`, `city`, `district`, `detail`, `label`, `is_default`) VALUES
(1, 1, '李小雨', '13800138000', '广东省', '深圳市', '南山区', '科技园南路 8 号 3 栋 502', '公司', 1),
(2, 2, '王大山', '13800138001', '广东省', '深圳市', '福田区', '莲花路 66 号 A 座 1201', '家', 1);

-- ---------------------------------------------------------------------
-- 三分支演示订单：待付款 / 待接单（已支付）/ 已完成
-- 时间用相对 NOW()，保证每次复位后"刚刚下单"，待付款单不会立刻被超时任务取消
-- ---------------------------------------------------------------------
INSERT INTO `orders` (`id`, `number`, `status`, `user_id`, `address_book_id`, `consignee`, `phone`, `address`, `amount`, `remark`, `pay_method`, `order_time`, `checkout_time`, `complete_time`, `idempotency_key`) VALUES
(1, 'YS20261125000001', 1, 1, 1, '李小雨', '13800138000', '广东省深圳市南山区科技园南路 8 号 3 栋 502', 30.00, '少放辣', NULL, DATE_SUB(NOW(), INTERVAL 5 MINUTE), NULL, NULL, 'demo-idem-0001'),
(2, 'YS20261125000002', 2, 1, 1, '李小雨', '13800138000', '广东省深圳市南山区科技园南路 8 号 3 栋 502', 44.00, '', 1, DATE_SUB(NOW(), INTERVAL 20 MINUTE), DATE_SUB(NOW(), INTERVAL 19 MINUTE), NULL, 'demo-idem-0002'),
(3, 'YS20261125000003', 5, 2, 2, '王大山', '13800138001', '广东省深圳市福田区莲花路 66 号 A 座 1201', 32.00, '餐具一份', 1, DATE_SUB(NOW(), INTERVAL 1 DAY), DATE_SUB(NOW(), INTERVAL 1 DAY), DATE_SUB(NOW(), INTERVAL 23 HOUR), 'demo-idem-0003');

INSERT INTO `order_detail` (`order_id`, `dish_id`, `setmeal_id`, `name`, `image`, `flavor`, `number`, `amount`) VALUES
(1, 1,  NULL, '宫保鸡丁', '/images/dish/gongbao.jpg', '微辣', 1, 28.00),
(1, 14, NULL, '米饭',     '/images/dish/mifan.jpg',   NULL,   1,  2.00),
(2, 5,  NULL, '红烧肉',   '/images/dish/hongshao.jpg','不要葱', 1, 42.00),
(2, 14, NULL, '米饭',     '/images/dish/mifan.jpg',   NULL,   1,  2.00),
(3, NULL, 1,  '单人工作餐','/images/setmeal/work.jpg', NULL, 1, 32.00);

INSERT INTO `payment_record` (`order_id`, `order_number`, `pay_no`, `trade_no`, `amount`, `pay_method`, `status`, `pay_time`, `idempotency_key`) VALUES
(2, 'YS20261125000002', 'PAY202611251202100001', 'MOCKTRADE0000000001', 44.00, 1, 1, DATE_SUB(NOW(), INTERVAL 19 MINUTE), 'demo-pay-idem-0001'),
(3, 'YS20261125000003', 'PAY202611241821000001', 'MOCKTRADE0000000002', 32.00, 1, 1, DATE_SUB(NOW(), INTERVAL 1 DAY), 'demo-pay-idem-0002');

-- ---------------------------------------------------------------------
-- 菜品评价（覆盖 4-5 星与少量 3 星，用于菜单评分与详情页评论）
-- ---------------------------------------------------------------------
INSERT INTO `dish_review` (`dish_id`, `user_id`, `nickname`, `rating`, `content`, `create_time`) VALUES
(1, 1, '李小雨', 5, '花生米很脆，辣度刚好，下饭神器', DATE_SUB(NOW(), INTERVAL 2 HOUR)),
(1, 2, '王大山', 4, '味道正，就是鸡丁再多点更值', DATE_SUB(NOW(), INTERVAL 1 DAY)),
(1, 3, '食客8823', 5, '第 N 次回购了，稳定好吃', DATE_SUB(NOW(), INTERVAL 3 DAY)),
(2, 1, '李小雨', 5, '麻味很足，豆腐嫩得刚好，拌饭一绝', DATE_SUB(NOW(), INTERVAL 5 HOUR)),
(2, 4, '食客1207', 3, '口味偏咸了点，希望下次少放盐', DATE_SUB(NOW(), INTERVAL 2 DAY)),
(3, 2, '王大山', 5, '肉片厚实，红油够劲，冬天吃着暖和', DATE_SUB(NOW(), INTERVAL 8 HOUR)),
(4, 5, '食客4411', 4, '酸甜适口，笋丝脆，就是量偏小', DATE_SUB(NOW(), INTERVAL 1 DAY)),
(5, 1, '李小雨', 5, '肥而不腻，入口即化，值得等那 40 分钟', DATE_SUB(NOW(), INTERVAL 6 HOUR)),
(5, 3, '食客8823', 5, '本店最好吃的一道，没有之一', DATE_SUB(NOW(), INTERVAL 4 DAY)),
(6, 2, '王大山', 4, '外酥里嫩，糖醋比例舒服', DATE_SUB(NOW(), INTERVAL 12 HOUR)),
(7, 4, '食客1207', 4, '锅气足，腊肉香，配米饭刚好', DATE_SUB(NOW(), INTERVAL 9 HOUR)),
(8, 5, '食客4411', 5, '青菜很新鲜，油不大，吃着舒服', DATE_SUB(NOW(), INTERVAL 3 HOUR)),
(9, 1, '李小雨', 4, '蒜香够，西兰花火候刚好不面', DATE_SUB(NOW(), INTERVAL 20 HOUR)),
(10, 3, '食客8823', 5, '干辣椒炝得香，包菜脆爽', DATE_SUB(NOW(), INTERVAL 2 DAY)),
(11, 2, '王大山', 4, '家常味道，番茄给得实诚', DATE_SUB(NOW(), INTERVAL 7 HOUR)),
(12, 4, '食客1207', 5, '汤清不油，冬瓜炖得透，排骨给得多', DATE_SUB(NOW(), INTERVAL 11 HOUR)),
(13, 5, '食客4411', 4, '清爽解腻，配重口菜刚好', DATE_SUB(NOW(), INTERVAL 1 DAY)),
(15, 1, '李小雨', 5, '粒粒分明，火腿丁不少，锅气足', DATE_SUB(NOW(), INTERVAL 4 HOUR)),
(16, 3, '食客8823', 4, '面条筋道，汤底有骨香', DATE_SUB(NOW(), INTERVAL 2 DAY)),
(17, 2, '王大山', 5, '冰得很到位，酸甜解辣', DATE_SUB(NOW(), INTERVAL 5 HOUR)),
(18, 4, '食客1207', 4, '柠檬是现切的，清爽', DATE_SUB(NOW(), INTERVAL 1 DAY)),
(19, 5, '食客4411', 3, '就是普通罐装可乐，胜在够冰', DATE_SUB(NOW(), INTERVAL 2 DAY)),
(21, 1, '李小雨', 5, '现磨的豆香浓，不甜，配油条刚好', DATE_SUB(NOW(), INTERVAL 9 HOUR));


-- ---------------------------------------------------------------------
-- 校验
-- ---------------------------------------------------------------------
SELECT 'dish' AS t, COUNT(*) AS c FROM `dish`
UNION ALL SELECT 'orders', COUNT(*) FROM `orders`
UNION ALL SELECT 'orders_status_1', COUNT(*) FROM `orders` WHERE `status` = 1
UNION ALL SELECT 'orders_status_2', COUNT(*) FROM `orders` WHERE `status` = 2
UNION ALL SELECT 'orders_status_5', COUNT(*) FROM `orders` WHERE `status` = 5
UNION ALL SELECT 'dish_review', COUNT(*) FROM `dish_review`;

-- ---------------------------------------------------------------------
-- HIST-ORDERS 历史订单（近 13 天，供「经营统计」与「后台趋势」有形状）
-- 金额 = 明细之和；15 号是退款单，用来验证营业额口径（已退款不计）
-- ---------------------------------------------------------------------
INSERT INTO `orders` (`id`, `number`, `status`, `user_id`, `address_book_id`, `consignee`, `phone`, `address`, `amount`, `remark`, `pay_method`, `order_time`, `checkout_time`, `complete_time`, `idempotency_key`) VALUES
(4,  'YS20261114000004', 5, 1, 1, '李小雨', '13800138000', '广东省深圳市南山区科技园南路 8 号 3 栋 502', 30.00, '', 1, DATE_SUB(NOW(), INTERVAL 3 DAY), DATE_SUB(NOW(), INTERVAL 3 DAY), DATE_SUB(NOW(), INTERVAL 3 DAY), 'demo-idem-0004'),
(5,  'YS20261114000005', 5, 2, 2, '王大山', '13800138001', '广东省深圳市福田区莲花路 66 号 A 座 1201', 20.00, '不要香菜', 1, DATE_SUB(NOW(), INTERVAL 3 DAY), DATE_SUB(NOW(), INTERVAL 3 DAY), DATE_SUB(NOW(), INTERVAL 3 DAY), 'demo-idem-0005'),
(6,  'YS20261112000006', 5, 1, 1, '李小雨', '13800138000', '广东省深圳市南山区科技园南路 8 号 3 栋 502', 44.00, '', 1, DATE_SUB(NOW(), INTERVAL 5 DAY), DATE_SUB(NOW(), INTERVAL 5 DAY), DATE_SUB(NOW(), INTERVAL 5 DAY), 'demo-idem-0006'),
(7,  'YS20261111000007', 5, 3, 2, '王大山', '13800138001', '广东省深圳市福田区莲花路 66 号 A 座 1201', 59.00, '多给双筷子', 1, DATE_SUB(NOW(), INTERVAL 6 DAY), DATE_SUB(NOW(), INTERVAL 6 DAY), DATE_SUB(NOW(), INTERVAL 6 DAY), 'demo-idem-0007'),
(8,  'YS20261109000008', 5, 4, 1, '李小雨', '13800138000', '广东省深圳市南山区科技园南路 8 号 3 栋 502', 44.00, '', 1, DATE_SUB(NOW(), INTERVAL 8 DAY), DATE_SUB(NOW(), INTERVAL 8 DAY), DATE_SUB(NOW(), INTERVAL 8 DAY), 'demo-idem-0008'),
(9,  'YS20261108000009', 5, 2, 2, '王大山', '13800138001', '广东省深圳市福田区莲花路 66 号 A 座 1201', 28.00, '', 1, DATE_SUB(NOW(), INTERVAL 9 DAY), DATE_SUB(NOW(), INTERVAL 9 DAY), DATE_SUB(NOW(), INTERVAL 9 DAY), 'demo-idem-0009'),
(10, 'YS20261107000010', 5, 1, 1, '李小雨', '13800138000', '广东省深圳市南山区科技园南路 8 号 3 栋 502', 32.00, '不要辣', 1, DATE_SUB(NOW(), INTERVAL 10 DAY), DATE_SUB(NOW(), INTERVAL 10 DAY), DATE_SUB(NOW(), INTERVAL 10 DAY), 'demo-idem-0010'),
(11, 'YS20261106000011', 5, 3, 1, '李小雨', '13800138000', '广东省深圳市南山区科技园南路 8 号 3 栋 502', 31.00, '', 1, DATE_SUB(NOW(), INTERVAL 11 DAY), DATE_SUB(NOW(), INTERVAL 11 DAY), DATE_SUB(NOW(), INTERVAL 11 DAY), 'demo-idem-0011'),
(12, 'YS20261105000012', 5, 4, 2, '王大山', '13800138001', '广东省深圳市福田区莲花路 66 号 A 座 1201', 24.00, '', 1, DATE_SUB(NOW(), INTERVAL 12 DAY), DATE_SUB(NOW(), INTERVAL 12 DAY), DATE_SUB(NOW(), INTERVAL 12 DAY), 'demo-idem-0012'),
(13, 'YS20261113000013', 5, 2, 2, '王大山', '13800138001', '广东省深圳市福田区莲花路 66 号 A 座 1201', 26.00, '', 1, DATE_SUB(NOW(), INTERVAL 4 DAY), DATE_SUB(NOW(), INTERVAL 4 DAY), DATE_SUB(NOW(), INTERVAL 4 DAY), 'demo-idem-0013'),
(14, 'YS20261115000014', 5, 1, 1, '李小雨', '13800138000', '广东省深圳市南山区科技园南路 8 号 3 栋 502', 10.00, '', 1, DATE_SUB(NOW(), INTERVAL 2 DAY), DATE_SUB(NOW(), INTERVAL 2 DAY), DATE_SUB(NOW(), INTERVAL 2 DAY), 'demo-idem-0014'),
(15, 'YS20261110000015', 7, 4, 1, '李小雨', '13800138000', '广东省深圳市南山区科技园南路 8 号 3 栋 502', 38.00, '临时有事，申请退款', 1, DATE_SUB(NOW(), INTERVAL 7 DAY), DATE_SUB(NOW(), INTERVAL 7 DAY), NULL, 'demo-idem-0015');

UPDATE `orders` SET `cancel_time` = DATE_SUB(NOW(), INTERVAL 7 DAY), `cancel_reason` = '顾客申请退款'
 WHERE `id` = 15;

INSERT INTO `order_detail` (`order_id`, `dish_id`, `setmeal_id`, `name`, `image`, `flavor`, `number`, `amount`) VALUES
(4,  1,  NULL, '宫保鸡丁', '/images/dish/gongbao.jpg', '微辣',       1, 28.00),
(4,  14, NULL, '米饭',     '/images/dish/mifan.jpg',   NULL,         1,  2.00),
(5,  2,  NULL, '麻婆豆腐', '/images/dish/mapo.jpg',    '中辣、不要香菜', 1, 18.00),
(5,  14, NULL, '米饭',     '/images/dish/mifan.jpg',   NULL,         1,  2.00),
(6,  5,  NULL, '红烧肉',   '/images/dish/hongshao.jpg','不要葱',      1, 42.00),
(6,  14, NULL, '米饭',     '/images/dish/mifan.jpg',   NULL,         1,  2.00),
(7,  6,  NULL, '糖醋排骨', '/images/dish/tangcu.jpg',  NULL,         1, 45.00),
(7,  8,  NULL, '清炒时蔬', '/images/dish/shishu.jpg',  NULL,         1, 12.00),
(7,  14, NULL, '米饭',     '/images/dish/mifan.jpg',   NULL,         1,  2.00),
(8,  3,  NULL, '水煮肉片', '/images/dish/shuizhu.jpg', '重辣、免蒜',   1, 38.00),
(8,  14, NULL, '米饭',     '/images/dish/mifan.jpg',   NULL,         1,  2.00),
(8,  19, NULL, '可乐',     '/images/dish/kele.jpg',    NULL,         1,  4.00),
(9,  4,  NULL, '鱼香肉丝', '/images/dish/yuxiang.jpg', NULL,         1, 26.00),
(9,  14, NULL, '米饭',     '/images/dish/mifan.jpg',   NULL,         1,  2.00),
(10, 7,  NULL, '干锅花菜', '/images/dish/huacai.jpg',  '微辣',       1, 24.00),
(10, 14, NULL, '米饭',     '/images/dish/mifan.jpg',   NULL,         1,  2.00),
(10, 17, NULL, '酸梅汤',   '/images/dish/suanmei.jpg', NULL,         1,  6.00),
(11, 9,  NULL, '蒜蓉西兰花','/images/dish/xilanhua.jpg',NULL,        1, 16.00),
(11, 15, NULL, '蛋炒饭',   '/images/dish/chaofan.jpg', NULL,         1, 15.00),
(12, 12, NULL, '冬瓜排骨汤','/images/dish/donggua.jpg',NULL,         1, 22.00),
(12, 14, NULL, '米饭',     '/images/dish/mifan.jpg',   NULL,         1,  2.00),
(13, 10, NULL, '手撕包菜', '/images/dish/baocai.jpg',  NULL,         1, 14.00),
(13, 16, NULL, '手工面',   '/images/dish/mian.jpg',    NULL,         1, 12.00),
(14, 13, NULL, '紫菜蛋花汤','/images/dish/zicai.jpg',  NULL,         1,  8.00),
(14, 14, NULL, '米饭',     '/images/dish/mifan.jpg',   NULL,         1,  2.00),
(15, 2,  NULL, '麻婆豆腐', '/images/dish/mapo.jpg',    '微辣',       1, 18.00),
(15, 15, NULL, '蛋炒饭',   '/images/dish/chaofan.jpg', NULL,         1, 15.00),
(15, 18, NULL, '柠檬水',   '/images/dish/ningmeng.jpg',NULL,         1,  5.00);

INSERT INTO `payment_record` (`order_id`, `order_number`, `pay_no`, `trade_no`, `amount`, `pay_method`, `status`, `pay_time`, `idempotency_key`) VALUES
(4,  'YS20261114000004', 'PAY202611140000004', 'MOCKTRADE0000000004', 30.00, 1, 1, DATE_SUB(NOW(), INTERVAL 3 DAY),  'demo-pay-idem-0004'),
(5,  'YS20261114000005', 'PAY202611140000005', 'MOCKTRADE0000000005', 20.00, 1, 1, DATE_SUB(NOW(), INTERVAL 3 DAY),  'demo-pay-idem-0005'),
(6,  'YS20261112000006', 'PAY202611120000006', 'MOCKTRADE0000000006', 44.00, 1, 1, DATE_SUB(NOW(), INTERVAL 5 DAY),  'demo-pay-idem-0006'),
(7,  'YS20261111000007', 'PAY202611110000007', 'MOCKTRADE0000000007', 59.00, 1, 1, DATE_SUB(NOW(), INTERVAL 6 DAY),  'demo-pay-idem-0007'),
(8,  'YS20261109000008', 'PAY202611090000008', 'MOCKTRADE0000000008', 44.00, 1, 1, DATE_SUB(NOW(), INTERVAL 8 DAY),  'demo-pay-idem-0008'),
(9,  'YS20261108000009', 'PAY202611080000009', 'MOCKTRADE0000000009', 28.00, 1, 1, DATE_SUB(NOW(), INTERVAL 9 DAY),  'demo-pay-idem-0009'),
(10, 'YS20261107000010', 'PAY202611070000010', 'MOCKTRADE0000000010', 32.00, 1, 1, DATE_SUB(NOW(), INTERVAL 10 DAY), 'demo-pay-idem-0010'),
(11, 'YS20261106000011', 'PAY202611060000011', 'MOCKTRADE0000000011', 31.00, 1, 1, DATE_SUB(NOW(), INTERVAL 11 DAY), 'demo-pay-idem-0011'),
(12, 'YS20261105000012', 'PAY202611050000012', 'MOCKTRADE0000000012', 24.00, 1, 1, DATE_SUB(NOW(), INTERVAL 12 DAY), 'demo-pay-idem-0012'),
(13, 'YS20261113000013', 'PAY202611130000013', 'MOCKTRADE0000000013', 26.00, 1, 1, DATE_SUB(NOW(), INTERVAL 4 DAY),  'demo-pay-idem-0013'),
(14, 'YS20261115000014', 'PAY202611150000014', 'MOCKTRADE0000000014', 10.00, 1, 1, DATE_SUB(NOW(), INTERVAL 2 DAY),  'demo-pay-idem-0014'),
(15, 'YS20261110000015', 'PAY202611100000015', 'MOCKTRADE0000000015', 38.00, 1, 1, DATE_SUB(NOW(), INTERVAL 7 DAY),  'demo-pay-idem-0015');

-- ---------------------------------------------------------------------------
-- 会员积分演示数据（W14）
--
-- 为什么需要：会员页在全新部署时是空的（4 个 KPI 全 0、5 档分布全 0），
-- 看不出这个功能长什么样。给两个演示用户各配一档，页面立刻有对比。
--
-- 为什么两个人配不同档：只配一个人看不出「分档」这件事。
-- 李小雨放在黄金档（2000/5000 之间），王大山放在白银档，
-- 这样进度条、占比、门槛文案都能看到实际效果。
--
-- 为什么 total_earned 大于 balance：等级看的是「历史共获得」，
-- 花掉的积分不应该让用户掉级。故意这样配，顺带演示这个口径。
-- ---------------------------------------------------------------------------
INSERT INTO user_points (user_id, balance, total_earned, level, create_time, update_time) VALUES
  (1, 1250, 3200, 3, NOW(), NOW()),
  (2,  480,  680, 2, NOW(), NOW())
ON DUPLICATE KEY UPDATE balance = VALUES(balance), total_earned = VALUES(total_earned), level = VALUES(level);

-- 积分流水：解释上面两个数字怎么来的。
-- 没有流水只有余额，运营查账时看不出「这 1250 分是哪来的」。
INSERT INTO user_points_log (user_id, order_id, type, change_amount, balance_after, remark, create_time) VALUES
  (1, NULL, 1, 2000, 2000, '历史订单累计（切换积分功能前的存量）', NOW()),
  (1, NULL, 1, 1200, 3200, '历史订单累计（切换积分功能前的存量）', NOW()),
  (1, NULL, 2,  1950, 1250, '历史兑换消耗', NOW()),
  (2, NULL, 1,  680,  680, '历史订单累计（切换积分功能前的存量）', NOW());

-- ---------------------------------------------------------------------------
-- 骑手演示数据（W14）
--
-- 为什么需要：配送页和运营监控的「骑手排行」在全新部署时是空的，
-- 看不出这个功能长什么样。给三个骑手，其中两个在线一个离线，
-- 页面上「在线 2/3」「空闲 1」这些数字才有意义。
--
-- total_orders 故意给不同值：排行按完成单量排，一样多就看不出排序。
-- ---------------------------------------------------------------------------
INSERT INTO rider (id, name, phone, status, current_orders, total_orders, rating, deleted, create_time, update_time) VALUES
  (1, '张迅',  '13900001001', 1, 2, 186, 4.90, 0, NOW(), NOW()),
  (2, '李捷',  '13900001002', 1, 0, 142, 4.75, 0, NOW(), NOW()),
  (3, '王稳',  '13900001003', 3, 0,  97, 4.60, 0, NOW(), NOW())
ON DUPLICATE KEY UPDATE name = VALUES(name), status = VALUES(status),
  current_orders = VALUES(current_orders), total_orders = VALUES(total_orders), rating = VALUES(rating);

-- ---------------------------------------------------------------------------
-- 库存演示数据（W14）
--
-- 为什么需要：全新部署时 dish_stock 是空的，库存页和运营监控都显示 0，
-- 「限量」这个功能看不出效果。给几道菜设不同状态：
--   宫保鸡丁 30 份（正常）· 红烧肉 4 份（低于阈值 5，触发低库存预警）
--   清炒时蔬 沽清（演示顾客端看不到）
-- 其余菜不设行，由 getOrInit 按「不限量」懒加载 —— 这正是默认语义。
-- ---------------------------------------------------------------------------
INSERT INTO dish_stock (dish_id, stock_date, total_stock, sold_count, soldout, create_time, update_time)
SELECT d.id, CURDATE(),
       CASE d.name WHEN '宫保鸡丁' THEN 30 WHEN '红烧肉' THEN 4 ELSE 100 END,
       CASE d.name WHEN '宫保鸡丁' THEN 8  WHEN '红烧肉' THEN 3 ELSE 2  END,
       CASE d.name WHEN '清炒时蔬' THEN 1 ELSE 0 END,
       NOW(), NOW()
FROM dish d
WHERE d.name IN ('宫保鸡丁', '红烧肉', '清炒时蔬', '麻婆豆腐', '米饭')
ON DUPLICATE KEY UPDATE total_stock = VALUES(total_stock), sold_count = VALUES(sold_count), soldout = VALUES(soldout);

-- ---------------------------------------------------------------------------
-- 站内消息演示数据（W14）
--
-- 为什么需要：消息中心在全新部署时是空的，看不出这个页面长什么样。
-- 三种类型各给一条，页面的类型标签、颜色区分、未读红点都能看到效果。
-- ---------------------------------------------------------------------------
INSERT INTO notification (user_id, type, title, content, read_flag, create_time) VALUES
  (1, 1, '订单已完成',       '您的订单 YS202612110001 已送达，欢迎评价',        0, DATE_SUB(NOW(), INTERVAL 5 MINUTE)),
  (1, 2, '您有一张券即将过期', '满 50 减 10 的券还有 2 天到期，别忘了用',        0, DATE_SUB(NOW(), INTERVAL 2 HOUR)),
  (1, 3, '系统维护通知',      '今晚 23:00-24:00 系统升级，期间可能无法下单',    1, DATE_SUB(NOW(), INTERVAL 1 DAY)),
  (2, 1, '订单已接单',       '商家已接单，正在为您准备',                    0, DATE_SUB(NOW(), INTERVAL 20 MINUTE));
