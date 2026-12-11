-- =====================================================================
-- 云膳外卖 · 扩展表（W12）
--
-- 16 → 33 张表。新增的 17 张围绕六块业务：
--   营销（coupon / coupon_template / coupon_use_record）
--   会员（user_points / user_points_log / member_level_rule）
--   库存（dish_stock / stock_soldout_record）
--   配送（rider / rider_location / delivery_task）
--   预约（reservation）
--   收藏（user_favorite / user_browse_history）
--   消息（notification）
--   对账（daily_reconciliation / refund_record）
--
-- 设计原则与既有 16 张表一致：
--   1. 金额一律 DECIMAL(10,2)，不用 FLOAT/DOUBLE
--   2. 软删除用 deleted 列，不物理删
--   3. 幂等靠唯一索引，不靠应用层先查后插
--   4. 可空唯一列写 NULL 不写空串（空串会互相打架）
-- =====================================================================

-- ---------------------------------------------------------------------
-- 17. coupon_template —— 优惠券模板（商家/后台发行，顾客领取）
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `coupon_template` (
  `id`             BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
  `name`           VARCHAR(64)   NOT NULL COMMENT '券名称，如「满 50 减 10」',
  `type`           TINYINT       NOT NULL DEFAULT 1 COMMENT '类型：1 满减 2 折扣 3 无门槛',
  `threshold`      DECIMAL(10,2) NOT NULL DEFAULT 0.00 COMMENT '使用门槛（满多少可用）；0 表示无门槛',
  `discount`       DECIMAL(10,2) NOT NULL DEFAULT 0.00 COMMENT '满减金额（type=1 用）',
  `discount_rate`  DECIMAL(4,2)  DEFAULT NULL COMMENT '折扣率（type=2 用），0.85 表示 85 折',
  `max_discount`   DECIMAL(10,2) DEFAULT NULL COMMENT '折扣券封顶金额（type=2 用，防止大额单折太多）',
  `total_count`    INT           NOT NULL DEFAULT 0 COMMENT '发行总量；0 表示不限量',
  `issued_count`   INT           NOT NULL DEFAULT 0 COMMENT '已发放数量',
  `per_user_limit` INT           NOT NULL DEFAULT 1 COMMENT '每人限领张数',
  `valid_days`     INT           NOT NULL DEFAULT 7 COMMENT '领取后有效天数',
  `start_time`     DATETIME      DEFAULT NULL COMMENT '可领取开始时间；NULL 表示立即',
  `end_time`       DATETIME      DEFAULT NULL COMMENT '可领取结束时间；NULL 表示长期',
  `status`         TINYINT       NOT NULL DEFAULT 1 COMMENT '1 启用 0 停用',
  `scope`          TINYINT       NOT NULL DEFAULT 1 COMMENT '适用范围：1 全店 2 指定分类 3 指定菜品',
  `scope_ids`      VARCHAR(512)  DEFAULT NULL COMMENT '范围 id 列表，逗号分隔（scope≠1 时用）',
  `description`    VARCHAR(255)  DEFAULT NULL COMMENT '使用说明',
  `deleted`        TINYINT       NOT NULL DEFAULT 0 COMMENT '逻辑删除',
  `create_time`    DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time`    DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `create_user`    BIGINT        DEFAULT NULL,
  `update_user`    BIGINT        DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_coupon_tpl_status` (`status`, `deleted`),
  KEY `idx_coupon_tpl_time` (`start_time`, `end_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='优惠券模板';

-- ---------------------------------------------------------------------
-- 18. coupon —— 顾客持有的券（一券一行，用掉即核销）
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `coupon` (
  `id`          BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
  `template_id` BIGINT        NOT NULL COMMENT '来源模板',
  `user_id`     BIGINT        NOT NULL COMMENT '持有人',
  `name`        VARCHAR(64)   NOT NULL COMMENT '券名快照（模板改名不影响已领的券）',
  `type`        TINYINT       NOT NULL COMMENT '类型快照',
  `threshold`   DECIMAL(10,2) NOT NULL DEFAULT 0.00 COMMENT '门槛快照',
  `discount`    DECIMAL(10,2) NOT NULL DEFAULT 0.00 COMMENT '满减金额快照',
  `discount_rate`  DECIMAL(4,2)  DEFAULT NULL COMMENT '折扣率快照',
  `max_discount`   DECIMAL(10,2) DEFAULT NULL COMMENT '封顶快照',
  `scope`       TINYINT       NOT NULL DEFAULT 1 COMMENT '适用范围快照',
  `scope_ids`   VARCHAR(512)  DEFAULT NULL COMMENT '范围快照',
  `status`      TINYINT       NOT NULL DEFAULT 1 COMMENT '1 未使用 2 已使用 3 已过期',
  `expire_time` DATETIME      NOT NULL COMMENT '过期时间',
  `use_time`    DATETIME      DEFAULT NULL COMMENT '使用时间',
  `order_id`    BIGINT        DEFAULT NULL COMMENT '核销订单（退款时据此退回）',
  `create_time` DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_coupon_user` (`user_id`, `status`, `expire_time`),
  KEY `idx_coupon_order` (`order_id`),
  KEY `idx_coupon_tpl_user` (`template_id`, `user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='顾客持有的优惠券';

-- ---------------------------------------------------------------------
-- 19. coupon_use_record —— 券核销流水（对账与防重复核销）
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `coupon_use_record` (
  `id`          BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
  `coupon_id`   BIGINT        NOT NULL COMMENT '券 id',
  `order_id`    BIGINT        NOT NULL COMMENT '订单 id',
  `user_id`     BIGINT        NOT NULL COMMENT '用户',
  `discount_amount` DECIMAL(10,2) NOT NULL COMMENT '实际抵扣金额',
  `reverted`    TINYINT       NOT NULL DEFAULT 0 COMMENT '是否已因退款回退',
  `create_time` DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  -- 一张券只能核销一次；订单退款回退后 reverted=1，不删记录（要留痕）
  UNIQUE KEY `uk_coupon_use` (`coupon_id`),
  KEY `idx_coupon_use_order` (`order_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='优惠券核销流水';

-- ---------------------------------------------------------------------
-- 20. user_points —— 顾客积分余额
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `user_points` (
  `id`          BIGINT     NOT NULL AUTO_INCREMENT,
  `user_id`     BIGINT     NOT NULL COMMENT '用户',
  `balance`     INT        NOT NULL DEFAULT 0 COMMENT '当前积分余额',
  `total_earned` INT       NOT NULL DEFAULT 0 COMMENT '累计获得（只增不减，用于升级判定）',
  `level`       TINYINT    NOT NULL DEFAULT 1 COMMENT '会员等级 1-5',
  `create_time` DATETIME   NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` DATETIME   NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_points_user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='顾客积分与等级';

-- ---------------------------------------------------------------------
-- 21. user_points_log —— 积分流水（每一笔变动都要能追溯）
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `user_points_log` (
  `id`          BIGINT     NOT NULL AUTO_INCREMENT,
  `user_id`     BIGINT     NOT NULL,
  `change_amount` INT      NOT NULL COMMENT '变动值：正为获得，负为消耗',
  `balance_after` INT      NOT NULL COMMENT '变动后余额（对账用）',
  `type`        TINYINT    NOT NULL COMMENT '1 下单获得 2 兑换消耗 3 退款扣回 4 管理员调整',
  `order_id`    BIGINT     DEFAULT NULL COMMENT '关联订单',
  `remark`      VARCHAR(255) DEFAULT NULL,
  `create_time` DATETIME   NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_points_log_user` (`user_id`, `create_time`),
  -- 同一订单只发一次积分，防止重复发放
  UNIQUE KEY `uk_points_order_type` (`order_id`, `type`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='积分流水';

-- ---------------------------------------------------------------------
-- 22. member_level_rule —— 会员等级规则（可配，不硬编码）
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `member_level_rule` (
  `id`            BIGINT       NOT NULL AUTO_INCREMENT,
  `level`         TINYINT      NOT NULL COMMENT '等级 1-5',
  `name`          VARCHAR(32)  NOT NULL COMMENT '等级名，如「青铜」',
  `min_points`    INT          NOT NULL DEFAULT 0 COMMENT '升级所需累计积分',
  `points_rate`   DECIMAL(4,2) NOT NULL DEFAULT 1.00 COMMENT '积分倍率，1.00 表示 1 元 1 分',
  `discount_rate` DECIMAL(4,2) NOT NULL DEFAULT 1.00 COMMENT '会员折扣，0.95 表示 95 折',
  `icon`          VARCHAR(64)  DEFAULT NULL COMMENT '等级图标（emoji 或图片路径）',
  `benefits`      VARCHAR(512) DEFAULT NULL COMMENT '权益说明',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_level` (`level`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='会员等级规则';

-- ---------------------------------------------------------------------
-- 23. dish_stock —— 菜品日库存（沽清）
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `dish_stock` (
  `id`            BIGINT   NOT NULL AUTO_INCREMENT,
  `dish_id`       BIGINT   NOT NULL COMMENT '菜品 id',
  `stock_date`    DATE     NOT NULL COMMENT '库存日期（按天重置）',
  `total_stock`   INT      NOT NULL DEFAULT 0 COMMENT '当日总量',
  `sold_count`    INT      NOT NULL DEFAULT 0 COMMENT '已售数量',
  `soldout`       TINYINT  NOT NULL DEFAULT 0 COMMENT '是否已沽清（1 手动手动沽清）',
  `create_time`   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time`   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  -- 一道菜一天只有一条库存记录
  UNIQUE KEY `uk_stock_dish_date` (`dish_id`, `stock_date`),
  KEY `idx_stock_date` (`stock_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='菜品日库存';

-- ---------------------------------------------------------------------
-- 24. stock_soldout_record —— 沽清操作记录（谁在什么时候关的）
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `stock_soldout_record` (
  `id`          BIGINT   NOT NULL AUTO_INCREMENT,
  `dish_id`     BIGINT   NOT NULL,
  `stock_date`  DATE     NOT NULL,
  `action`      TINYINT  NOT NULL COMMENT '1 沽清 2 恢复',
  `operator_id` BIGINT   DEFAULT NULL COMMENT '操作人（商家员工 id）',
  `reason`      VARCHAR(255) DEFAULT NULL,
  `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_soldout_dish_date` (`dish_id`, `stock_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='沽清操作记录';

-- ---------------------------------------------------------------------
-- 25. rider —— 骑手
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `rider` (
  `id`          BIGINT       NOT NULL AUTO_INCREMENT,
  `name`        VARCHAR(32)  NOT NULL COMMENT '姓名',
  `phone`       VARCHAR(20)  NOT NULL COMMENT '手机号',
  `status`      TINYINT      NOT NULL DEFAULT 1 COMMENT '1 空闲 2 配送中 3 离线',
  `current_orders` INT       NOT NULL DEFAULT 0 COMMENT '当前在手订单数',
  `total_orders`   INT       NOT NULL DEFAULT 0 COMMENT '累计完成单数',
  `rating`      DECIMAL(3,2) NOT NULL DEFAULT 5.00 COMMENT '评分 0-5',
  `deleted`     TINYINT      NOT NULL DEFAULT 0,
  `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_rider_phone` (`phone`),
  KEY `idx_rider_status` (`status`, `deleted`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='骑手';

-- ---------------------------------------------------------------------
-- 26. rider_location —— 骑手位置上报（轨迹）
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `rider_location` (
  `id`          BIGINT       NOT NULL AUTO_INCREMENT,
  `rider_id`    BIGINT       NOT NULL,
  `order_id`    BIGINT       DEFAULT NULL COMMENT '关联订单（配送中时必填）',
  `latitude`    DECIMAL(10,7) NOT NULL COMMENT '纬度',
  `longitude`   DECIMAL(10,7) NOT NULL COMMENT '经度',
  `speed`       DECIMAL(5,2) DEFAULT NULL COMMENT '速度 km/h',
  `report_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_loc_rider_time` (`rider_id`, `report_time`),
  KEY `idx_loc_order` (`order_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='骑手位置轨迹';

-- ---------------------------------------------------------------------
-- 27. delivery_task —— 配送任务（订单与骑手的关联）
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `delivery_task` (
  `id`          BIGINT       NOT NULL AUTO_INCREMENT,
  `order_id`    BIGINT       NOT NULL COMMENT '订单 id',
  `rider_id`    BIGINT       DEFAULT NULL COMMENT '骑手 id；NULL 表示待派',
  `status`      TINYINT      NOT NULL DEFAULT 1 COMMENT '1 待派 2 已派 3 已取货 4 已送达 5 已取消',
  `assign_time` DATETIME     DEFAULT NULL COMMENT '派单时间',
  `pickup_time` DATETIME     DEFAULT NULL COMMENT '取货时间',
  `arrive_time` DATETIME     DEFAULT NULL COMMENT '送达时间',
  `distance_km` DECIMAL(6,2) DEFAULT NULL COMMENT '配送距离',
  `remark`      VARCHAR(255) DEFAULT NULL,
  `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  -- 一单只有一个配送任务
  UNIQUE KEY `uk_delivery_order` (`order_id`),
  KEY `idx_delivery_rider` (`rider_id`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='配送任务';

-- ---------------------------------------------------------------------
-- 28. reservation —— 预约单（预订取餐时间）
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `reservation` (
  `id`             BIGINT       NOT NULL AUTO_INCREMENT,
  `reservation_no` VARCHAR(32)  NOT NULL COMMENT '预约单号',
  `user_id`        BIGINT       NOT NULL,
  `consignee`      VARCHAR(32)  NOT NULL COMMENT '取餐人',
  `phone`          VARCHAR(20)  NOT NULL,
  `reserve_date`   DATE         NOT NULL COMMENT '预约日期',
  `reserve_time`   VARCHAR(8)   NOT NULL COMMENT '预约时段，如 12:00',
  `pickup_type`    TINYINT      NOT NULL DEFAULT 1 COMMENT '1 到店自取 2 配送',
  `amount`         DECIMAL(10,2) NOT NULL DEFAULT 0.00 COMMENT '预估金额',
  `status`         TINYINT      NOT NULL DEFAULT 1 COMMENT '1 待确认 2 已确认 3 已完成 4 已取消',
  `remark`         VARCHAR(255) DEFAULT NULL,
  `items_json`     TEXT         DEFAULT NULL COMMENT '预约菜品明细（JSON 快照）',
  `create_time`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_reservation_no` (`reservation_no`),
  KEY `idx_reservation_user` (`user_id`, `reserve_date`),
  KEY `idx_reservation_date` (`reserve_date`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='预约单';

-- ---------------------------------------------------------------------
-- 29. user_favorite —— 收藏（菜品/套餐）
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `user_favorite` (
  `id`          BIGINT   NOT NULL AUTO_INCREMENT,
  `user_id`     BIGINT   NOT NULL,
  `target_type` TINYINT  NOT NULL COMMENT '1 菜品 2 套餐',
  `target_id`   BIGINT   NOT NULL,
  `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  -- 同一目标只能收藏一次
  UNIQUE KEY `uk_fav` (`user_id`, `target_type`, `target_id`),
  KEY `idx_fav_user` (`user_id`, `create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='收藏';

-- ---------------------------------------------------------------------
-- 30. user_browse_history —— 浏览历史
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `user_browse_history` (
  `id`          BIGINT   NOT NULL AUTO_INCREMENT,
  `user_id`     BIGINT   NOT NULL,
  `target_type` TINYINT  NOT NULL COMMENT '1 菜品 2 套餐',
  `target_id`   BIGINT   NOT NULL,
  `view_time`   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  -- 同一目标只留最近一次浏览，靠 upsert 更新 view_time
  UNIQUE KEY `uk_browse` (`user_id`, `target_type`, `target_id`),
  KEY `idx_browse_user_time` (`user_id`, `view_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='浏览历史';

-- ---------------------------------------------------------------------
-- 31. notification —— 站内消息
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `notification` (
  `id`          BIGINT       NOT NULL AUTO_INCREMENT,
  `user_id`     BIGINT       NOT NULL,
  `type`        TINYINT      NOT NULL COMMENT '1 订单 2 优惠券 3 系统 4 积分',
  `title`       VARCHAR(64)  NOT NULL,
  `content`     VARCHAR(512) NOT NULL,
  `related_id`  BIGINT       DEFAULT NULL COMMENT '关联业务 id（订单/券）',
  `read_flag`   TINYINT      NOT NULL DEFAULT 0 COMMENT '是否已读',
  `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_notify_user` (`user_id`, `read_flag`, `create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='站内消息';

-- ---------------------------------------------------------------------
-- 32. refund_record —— 退款记录（W3 有退款动作但没有独立流水表）
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `refund_record` (
  `id`            BIGINT        NOT NULL AUTO_INCREMENT,
  `order_id`      BIGINT        NOT NULL,
  `order_number`  VARCHAR(32)   NOT NULL COMMENT '订单号快照',
  `amount`        DECIMAL(10,2) NOT NULL COMMENT '退款金额',
  `reason`        VARCHAR(255)  DEFAULT NULL,
  `operator_type` TINYINT       NOT NULL COMMENT '1 商家 2 后台 3 系统超时',
  `operator_id`   BIGINT        DEFAULT NULL,
  `refund_no`     VARCHAR(64)   NOT NULL COMMENT '退款单号',
  `create_time`   DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_refund_no` (`refund_no`),
  -- 一单只退一次（重复退款会双倍损失）
  UNIQUE KEY `uk_refund_order` (`order_id`),
  KEY `idx_refund_time` (`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='退款记录';

-- ---------------------------------------------------------------------
-- 33. daily_reconciliation —— 日对账（每天一行，财务核对用）
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `daily_reconciliation` (
  `id`             BIGINT        NOT NULL AUTO_INCREMENT,
  `biz_date`       DATE          NOT NULL COMMENT '业务日期',
  `order_count`    INT           NOT NULL DEFAULT 0 COMMENT '订单总数',
  `paid_count`     INT           NOT NULL DEFAULT 0 COMMENT '已支付单数',
  `refund_count`   INT           NOT NULL DEFAULT 0 COMMENT '退款单数',
  `gross_amount`   DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '收款总额',
  `refund_amount`  DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '退款总额',
  `net_amount`     DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '净收入',
  `coupon_amount`  DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '优惠券抵扣总额',
  `avg_ticket`     DECIMAL(10,2) NOT NULL DEFAULT 0.00 COMMENT '客单价',
  `locked`         TINYINT       NOT NULL DEFAULT 0 COMMENT '是否已封账（封账后不再重算）',
  `create_time`    DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time`    DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_recon_date` (`biz_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='日对账';

-- ---------------------------------------------------------------------
-- orders 表补列：优惠券与积分（不重建表，用 ALTER 加列更安全）
-- ---------------------------------------------------------------------
-- ---------------------------------------------------------------------
-- orders 加列（幂等：MySQL 的 ADD COLUMN 不支持 IF NOT EXISTS，
-- 用存储过程查 information_schema 后决定要不要加）
-- ---------------------------------------------------------------------
DROP PROCEDURE IF EXISTS `yunshan_add_orders_column`;

DELIMITER $$
CREATE PROCEDURE `yunshan_add_orders_column`()
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.columns
                 WHERE table_schema = 'yunshan' AND table_name = 'orders'
                   AND column_name = 'coupon_id') THEN
    ALTER TABLE `orders`
      ADD COLUMN `coupon_id`     BIGINT        DEFAULT NULL COMMENT '使用的优惠券 id' AFTER `amount`,
      ADD COLUMN `coupon_amount` DECIMAL(10,2) NOT NULL DEFAULT 0.00 COMMENT '券抵扣金额' AFTER `coupon_id`,
      ADD COLUMN `points_used`   INT           NOT NULL DEFAULT 0 COMMENT '使用积分数' AFTER `coupon_amount`,
      ADD COLUMN `points_deduct` DECIMAL(10,2) NOT NULL DEFAULT 0.00 COMMENT '积分抵扣金额' AFTER `points_used`,
      ADD COLUMN `points_earned` INT           NOT NULL DEFAULT 0 COMMENT '本单获得积分' AFTER `points_deduct`,
      ADD COLUMN `pickup_type`   TINYINT       NOT NULL DEFAULT 2 COMMENT '1 到店自取 2 配送' AFTER `points_earned`,
      ADD COLUMN `reserve_time`  VARCHAR(8)    DEFAULT NULL COMMENT '预约取餐时间' AFTER `pickup_type`,
      ADD KEY `idx_orders_coupon` (`coupon_id`);
  END IF;
END$$
DELIMITER ;

CALL `yunshan_add_orders_column`();
DROP PROCEDURE IF EXISTS `yunshan_add_orders_column`;

