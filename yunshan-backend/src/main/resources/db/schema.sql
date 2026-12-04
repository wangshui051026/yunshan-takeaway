-- =====================================================================
-- 云膳外卖 · 数据结构（16 张表）
-- 口径：项目启动方案 V1.2 §2.3；字符集 utf8mb4；金额 DECIMAL(10,2)
-- 约定：表名 `user` 保留，SQL 中一律反引号转义（C2）
-- 用法：mysql -uroot -p < schema.sql   （脚本自带建库与 USE）
-- =====================================================================

CREATE DATABASE IF NOT EXISTS `yunshan` DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
USE `yunshan`;

SET NAMES utf8mb4;

DROP TABLE IF EXISTS `payment_record`;
DROP TABLE IF EXISTS `order_detail`;
DROP TABLE IF EXISTS `orders`;
DROP TABLE IF EXISTS `shopping_cart`;
DROP TABLE IF EXISTS `address_book`;
DROP TABLE IF EXISTS `setmeal_dish`;
DROP TABLE IF EXISTS `setmeal`;
DROP TABLE IF EXISTS `dish_flavor`;
DROP TABLE IF EXISTS `dish`;
DROP TABLE IF EXISTS `category`;
DROP TABLE IF EXISTS `employee`;
DROP TABLE IF EXISTS `dish_review`;
DROP TABLE IF EXISTS `operation_log`;
DROP TABLE IF EXISTS `admin`;
DROP TABLE IF EXISTS `shop_config`;
DROP TABLE IF EXISTS `user`;

-- ---------------------------------------------------------------------
-- 1. user —— 顾客账号（user 模块）
-- ---------------------------------------------------------------------
CREATE TABLE `user` (
  `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `openid`      VARCHAR(64)  DEFAULT NULL COMMENT '微信 openid（本地模拟生成）',
  `nickname`    VARCHAR(64)  NOT NULL COMMENT '昵称',
  `phone`       VARCHAR(20)  DEFAULT NULL COMMENT '手机号',
  `avatar`      VARCHAR(255) DEFAULT NULL COMMENT '头像路径（本地存储）',
  `gender`      TINYINT      NOT NULL DEFAULT 1 COMMENT '1男 2女 0未知',
  `status`      TINYINT      NOT NULL DEFAULT 1 COMMENT '1正常 0停用',
  `deleted`     TINYINT      NOT NULL DEFAULT 0 COMMENT '逻辑删除 0否 1是',
  `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `create_user` BIGINT       DEFAULT NULL COMMENT '创建人',
  `update_user` BIGINT       DEFAULT NULL COMMENT '更新人',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_openid` (`openid`),
  KEY `idx_user_phone` (`phone`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='顾客表';

-- ---------------------------------------------------------------------
-- 2. address_book —— 收货地址（user 模块）
-- ---------------------------------------------------------------------
CREATE TABLE `address_book` (
  `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `user_id`     BIGINT       NOT NULL COMMENT '所属顾客',
  `consignee`   VARCHAR(32)  NOT NULL COMMENT '收货人',
  `phone`       VARCHAR(20)  NOT NULL COMMENT '收货电话',
  `province`    VARCHAR(32)  DEFAULT NULL COMMENT '省',
  `city`        VARCHAR(32)  DEFAULT NULL COMMENT '市',
  `district`    VARCHAR(32)  DEFAULT NULL COMMENT '区',
  `detail`      VARCHAR(255) NOT NULL COMMENT '详细地址',
  `label`       VARCHAR(16)  DEFAULT NULL COMMENT '标签：家/公司/学校',
  `is_default`  TINYINT      NOT NULL DEFAULT 0 COMMENT '1默认 0非默认',
  `deleted`     TINYINT      NOT NULL DEFAULT 0 COMMENT '逻辑删除 0否 1是',
  `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `create_user` BIGINT       DEFAULT NULL COMMENT '创建人',
  `update_user` BIGINT       DEFAULT NULL COMMENT '更新人',
  PRIMARY KEY (`id`),
  KEY `idx_addr_user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='收货地址表';

-- ---------------------------------------------------------------------
-- 3. shopping_cart —— 购物车（user 模块）
-- ---------------------------------------------------------------------
CREATE TABLE `shopping_cart` (
  `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `user_id`     BIGINT       NOT NULL COMMENT '所属顾客',
  `dish_id`     BIGINT       DEFAULT NULL COMMENT '菜品 id（与 setmeal_id 二选一）',
  `setmeal_id`  BIGINT       DEFAULT NULL COMMENT '套餐 id',
  `name`        VARCHAR(64)  NOT NULL COMMENT '名称快照',
  `image`       VARCHAR(255) DEFAULT NULL COMMENT '图片快照',
  `flavor`      VARCHAR(255) DEFAULT NULL COMMENT '口味快照',
  `number`      INT          NOT NULL DEFAULT 1 COMMENT '数量',
  `amount`      DECIMAL(10,2) NOT NULL COMMENT '小计金额',
  `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_cart_user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='购物车表';

-- ---------------------------------------------------------------------
-- 4. employee —— 商家员工（shop 模块）
-- ---------------------------------------------------------------------
CREATE TABLE `employee` (
  `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `username`    VARCHAR(32)  NOT NULL COMMENT '登录名',
  `password`    VARCHAR(100) NOT NULL COMMENT 'BCrypt 密文',
  `name`        VARCHAR(32)  NOT NULL COMMENT '姓名',
  `phone`       VARCHAR(20)  NOT NULL COMMENT '手机号',
  `status`      TINYINT      NOT NULL DEFAULT 1 COMMENT '1启用 0禁用',
  `deleted`     TINYINT      NOT NULL DEFAULT 0 COMMENT '逻辑删除 0否 1是',
  `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `create_user` BIGINT       DEFAULT NULL COMMENT '创建人',
  `update_user` BIGINT       DEFAULT NULL COMMENT '更新人',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_employee_username` (`username`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='商家员工表';

-- ---------------------------------------------------------------------
-- 5. category —— 分类（shop 独占写）
-- ---------------------------------------------------------------------
CREATE TABLE `category` (
  `id`          BIGINT      NOT NULL AUTO_INCREMENT COMMENT '主键',
  `type`        TINYINT     NOT NULL COMMENT '1菜品分类 2套餐分类',
  `name`        VARCHAR(32) NOT NULL COMMENT '分类名称',
  `sort`        INT         NOT NULL DEFAULT 0 COMMENT '排序，越小越前',
  `status`      TINYINT     NOT NULL DEFAULT 1 COMMENT '1启用 0禁用',
  `deleted`     TINYINT     NOT NULL DEFAULT 0 COMMENT '逻辑删除 0否 1是',
  `create_time` DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `create_user` BIGINT      DEFAULT NULL COMMENT '创建人',
  `update_user` BIGINT      DEFAULT NULL COMMENT '更新人',
  PRIMARY KEY (`id`),
  KEY `idx_category_type` (`type`, `sort`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='分类表';

-- ---------------------------------------------------------------------
-- 6. dish —— 菜品（shop 独占写，user 端只读）
-- ---------------------------------------------------------------------
CREATE TABLE `dish` (
  `id`          BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
  `name`        VARCHAR(64)   NOT NULL COMMENT '菜品名称',
  `category_id` BIGINT        NOT NULL COMMENT '所属分类',
  `price`       DECIMAL(10,2) NOT NULL COMMENT '单价（元）',
  `image`       VARCHAR(255)  DEFAULT NULL COMMENT '图片路径',
  `description` VARCHAR(255)  DEFAULT NULL COMMENT '描述',
  `status`      TINYINT       NOT NULL DEFAULT 1 COMMENT '1起售 0停售',
  `sort`        INT           NOT NULL DEFAULT 0 COMMENT '排序',
  `deleted`     TINYINT       NOT NULL DEFAULT 0 COMMENT '逻辑删除 0否 1是',
  `create_time` DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `create_user` BIGINT        DEFAULT NULL COMMENT '创建人',
  `update_user` BIGINT        DEFAULT NULL COMMENT '更新人',
  PRIMARY KEY (`id`),
  KEY `idx_dish_category` (`category_id`),
  KEY `idx_dish_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='菜品表';

-- ---------------------------------------------------------------------
-- 7. dish_flavor —— 菜品口味（shop 独占写）
-- ---------------------------------------------------------------------
CREATE TABLE `dish_flavor` (
  `id`      BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `dish_id` BIGINT       NOT NULL COMMENT '菜品 id',
  `name`    VARCHAR(32)  NOT NULL COMMENT '口味名：辣度/忌口/温度',
  `value`   VARCHAR(512) NOT NULL COMMENT '可选值 JSON 数组',
  PRIMARY KEY (`id`),
  KEY `idx_flavor_dish` (`dish_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='菜品口味表';

-- ---------------------------------------------------------------------
-- 8. setmeal —— 套餐（shop 独占写）
-- ---------------------------------------------------------------------
CREATE TABLE `setmeal` (
  `id`          BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
  `name`        VARCHAR(64)   NOT NULL COMMENT '套餐名称',
  `category_id` BIGINT        NOT NULL COMMENT '所属分类（type=2）',
  `price`       DECIMAL(10,2) NOT NULL COMMENT '套餐价（元）',
  `image`       VARCHAR(255)  DEFAULT NULL COMMENT '图片路径',
  `description` VARCHAR(255)  DEFAULT NULL COMMENT '描述',
  `status`      TINYINT       NOT NULL DEFAULT 1 COMMENT '1起售 0停售',
  `deleted`     TINYINT       NOT NULL DEFAULT 0 COMMENT '逻辑删除 0否 1是',
  `create_time` DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `create_user` BIGINT        DEFAULT NULL COMMENT '创建人',
  `update_user` BIGINT        DEFAULT NULL COMMENT '更新人',
  PRIMARY KEY (`id`),
  KEY `idx_setmeal_category` (`category_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='套餐表';

-- ---------------------------------------------------------------------
-- 9. setmeal_dish —— 套餐菜品关系（shop 独占写）
-- ---------------------------------------------------------------------
CREATE TABLE `setmeal_dish` (
  `id`         BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
  `setmeal_id` BIGINT        NOT NULL COMMENT '套餐 id',
  `dish_id`    BIGINT        NOT NULL COMMENT '菜品 id',
  `name`       VARCHAR(64)   NOT NULL COMMENT '菜品名称快照',
  `price`      DECIMAL(10,2) NOT NULL COMMENT '菜品单价快照',
  `copies`     INT           NOT NULL DEFAULT 1 COMMENT '份数',
  PRIMARY KEY (`id`),
  KEY `idx_sd_setmeal` (`setmeal_id`),
  KEY `idx_sd_dish` (`dish_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='套餐菜品关系表';

-- ---------------------------------------------------------------------
-- 10. shop_config —— 店铺参数（图片存储路径等）
-- ---------------------------------------------------------------------
CREATE TABLE `shop_config` (
  `id`           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `config_key`   VARCHAR(64)  NOT NULL COMMENT '参数键',
  `config_value` VARCHAR(512) NOT NULL COMMENT '参数值',
  `remark`       VARCHAR(255) DEFAULT NULL COMMENT '说明',
  `update_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_config_key` (`config_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='店铺配置表';

-- ---------------------------------------------------------------------
-- 11. orders —— 订单主表（user + shop 共享，条件更新协调）
-- status：1待付款 2待接单 3已接单 4派送中 5已完成 6已取消 7已退款
-- ---------------------------------------------------------------------
CREATE TABLE `orders` (
  `id`              BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
  `number`          VARCHAR(32)   NOT NULL COMMENT '订单号',
  `status`          TINYINT       NOT NULL DEFAULT 1 COMMENT '1待付款 2待接单 3已接单 4派送中 5已完成 6已取消 7已退款',
  `user_id`         BIGINT        NOT NULL COMMENT '顾客 id',
  `address_book_id` BIGINT        DEFAULT NULL COMMENT '下单时使用的地址 id',
  `consignee`       VARCHAR(32)   NOT NULL COMMENT '收货人快照',
  `phone`           VARCHAR(20)   NOT NULL COMMENT '收货电话快照',
  `address`         VARCHAR(255)  NOT NULL COMMENT '收货地址快照',
  `amount`          DECIMAL(10,2) NOT NULL COMMENT '订单金额（后端重算，不信任前端）',
  `remark`          VARCHAR(255)  DEFAULT NULL COMMENT '备注',
  `pay_method`      TINYINT       DEFAULT NULL COMMENT '1模拟微信 2模拟余额',
  `order_time`      DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '下单时间',
  `checkout_time`   DATETIME      DEFAULT NULL COMMENT '支付时间',
  `cancel_time`     DATETIME      DEFAULT NULL COMMENT '取消时间',
  `cancel_reason`   VARCHAR(255)  DEFAULT NULL COMMENT '取消/拒单原因',
  `delivery_time`   DATETIME      DEFAULT NULL COMMENT '派送时间',
  `complete_time`   DATETIME      DEFAULT NULL COMMENT '完成时间',
  `idempotency_key` VARCHAR(64)   DEFAULT NULL COMMENT '下单幂等键',
  `create_time`     DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`     DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_orders_number` (`number`),
  UNIQUE KEY `uk_orders_idem` (`idempotency_key`),
  KEY `idx_orders_user` (`user_id`, `order_time`),
  KEY `idx_orders_status` (`status`, `order_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='订单主表';

-- ---------------------------------------------------------------------
-- 12. order_detail —— 订单明细（金额与口味均为快照）
-- ---------------------------------------------------------------------
CREATE TABLE `order_detail` (
  `id`         BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
  `order_id`   BIGINT        NOT NULL COMMENT '订单 id',
  `dish_id`    BIGINT        DEFAULT NULL COMMENT '菜品 id（与 setmeal_id 二选一）',
  `setmeal_id` BIGINT        DEFAULT NULL COMMENT '套餐 id',
  `name`       VARCHAR(64)   NOT NULL COMMENT '名称快照',
  `image`      VARCHAR(255)  DEFAULT NULL COMMENT '图片快照',
  `flavor`     VARCHAR(255)  DEFAULT NULL COMMENT '口味快照',
  `number`     INT           NOT NULL COMMENT '数量',
  `amount`     DECIMAL(10,2) NOT NULL COMMENT '小计',
  PRIMARY KEY (`id`),
  KEY `idx_detail_order` (`order_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='订单明细表';

-- ---------------------------------------------------------------------
-- 13. payment_record —— 支付流水（payment 模块，幂等）
-- ---------------------------------------------------------------------
CREATE TABLE `payment_record` (
  `id`              BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
  `order_id`        BIGINT        NOT NULL COMMENT '订单 id',
  `order_number`    VARCHAR(32)   NOT NULL COMMENT '订单号冗余，便于对账',
  `pay_no`          VARCHAR(64)   NOT NULL COMMENT '支付单号（模拟生成）',
  `trade_no`        VARCHAR(64)   DEFAULT NULL COMMENT '模拟第三方流水号',
  `amount`          DECIMAL(10,2) NOT NULL COMMENT '支付金额',
  `pay_method`      TINYINT       NOT NULL COMMENT '1模拟微信 2模拟余额',
  `status`          TINYINT       NOT NULL DEFAULT 1 COMMENT '1成功 0失败',
  `pay_time`        DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '支付时间',
  `idempotency_key` VARCHAR(64)   DEFAULT NULL COMMENT '支付幂等键',
  `create_time`     DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_pay_no` (`pay_no`),
  UNIQUE KEY `uk_pay_order` (`order_id`),
  UNIQUE KEY `uk_pay_idem` (`idempotency_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='支付流水表';

-- ---------------------------------------------------------------------
-- 14. admin —— 后台账号（补充表，A-01 独立账号体系）
-- ---------------------------------------------------------------------
CREATE TABLE `admin` (
  `id`              BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `username`        VARCHAR(32)  NOT NULL COMMENT '登录名',
  `password`        VARCHAR(100) NOT NULL COMMENT 'BCrypt 密文',
  `name`            VARCHAR(32)  NOT NULL COMMENT '姓名',
  `phone`           VARCHAR(20)  DEFAULT NULL COMMENT '手机号',
  `role`            TINYINT      NOT NULL DEFAULT 2 COMMENT '1超级管理员 2运营',
  `status`          TINYINT      NOT NULL DEFAULT 1 COMMENT '1启用 0停用（停用即时失效）',
  `last_login_time` DATETIME     DEFAULT NULL COMMENT '最后登录时间',
  `deleted`         TINYINT      NOT NULL DEFAULT 0 COMMENT '逻辑删除 0否 1是',
  `create_time`     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `create_user`     BIGINT       DEFAULT NULL COMMENT '创建人',
  `update_user`     BIGINT       DEFAULT NULL COMMENT '更新人',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_admin_username` (`username`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='后台账号表';

-- ---------------------------------------------------------------------
-- 15. operation_log —— 后台操作日志
-- ---------------------------------------------------------------------
CREATE TABLE `operation_log` (
  `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `source`      VARCHAR(16)  NOT NULL DEFAULT 'admin' COMMENT '操作来源：admin 后台 / shop 商家（W6）',
  `admin_id`    BIGINT       NOT NULL COMMENT '操作人 id（按 source 解释：admin.id 或 employee.id）',
  `admin_name`  VARCHAR(32)  NOT NULL COMMENT '操作人姓名快照',
  `module`      VARCHAR(32)  NOT NULL COMMENT '模块：订单/菜品/套餐/账号/配置',
  `operation`   VARCHAR(64)  NOT NULL COMMENT '动作描述',
  `request_uri` VARCHAR(255) DEFAULT NULL COMMENT '请求地址',
  `params`      TEXT         DEFAULT NULL COMMENT '请求参数（已脱敏）',
  `ip`          VARCHAR(64)  DEFAULT NULL COMMENT '来源 IP',
  `result`      TINYINT      NOT NULL DEFAULT 1 COMMENT '1成功 0失败',
  `cost_ms`     INT          DEFAULT NULL COMMENT '耗时毫秒',
  `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  -- W6 加 source：后台 admin.id=3 与商家 employee.id=3 是两个人，
  -- 没有这一列的话「#3 是谁」只能靠猜。索引也带上它，按来源筛才是走索引的。
  KEY `idx_log_source_id` (`source`, `admin_id`, `create_time`),
  KEY `idx_log_module` (`module`, `create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='操作日志表（后台 + 商家，按 source 区分）';


-- ---------------------------------------------------------------------
-- 16. dish_review —— 菜品评价（N-D06 补充表：菜单要展示评分与评论）
-- ---------------------------------------------------------------------
CREATE TABLE `dish_review` (
  `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `order_id`    BIGINT       DEFAULT NULL COMMENT '来源订单 id（种子老评价为 NULL；真实写评必填）',
  `dish_id`     BIGINT       NOT NULL COMMENT '菜品 id',
  `user_id`     BIGINT       NOT NULL COMMENT '评价人',
  `nickname`    VARCHAR(64)  NOT NULL COMMENT '昵称快照',
  `rating`      TINYINT      NOT NULL DEFAULT 5 COMMENT '评分 1-5 星',
  `content`     VARCHAR(255) NOT NULL COMMENT '评价内容',
  `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '评价时间',
  PRIMARY KEY (`id`),
  -- 一单一道菜只能评一次。MySQL 唯一索引对 NULL 不生效，
  -- 所以种子里的历史评价（order_id 为 NULL）不受约束，只有真实写评才被锁住。
  UNIQUE KEY `uk_review_order_dish` (`order_id`, `dish_id`),
  KEY `idx_review_dish` (`dish_id`, `create_time`),
  KEY `idx_review_rating` (`dish_id`, `rating`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='菜品评价表';

-- =====================================================================
-- 校验：应返回 16
-- =====================================================================
SELECT COUNT(*) AS table_count FROM information_schema.tables WHERE table_schema = 'yunshan';
