package com.yunshan.testsupport;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 测试数据清理器（W12）。
 *
 * <p><b>为什么需要它</b>：这个项目所有测试都连同一个真实 MySQL 库，
 * 跑完不清理。实例从 122 例涨到 239 例后暴露出问题：
 * <ul>
 *   <li>前一个测试把订单派给了某骑手，后一个测试再派同一单就报「已经是别人的任务」</li>
 *   <li>前一个测试把菜品删了，后一个测试查不到这个菜</li>
 *   <li>前一个测试占用了「admin」这个账号名，后一个测试建账号失败</li>
 * </ul>
 * 这些失败单独跑时不会出现，只有全量跑才暴露 —— 典型的测试隔离缺陷。
 *
 * <p><b>为什么清数据而不是让每个测试自己造</b>：造数据成本高且容易漏。
 * 清空「测试专属」的表比让每个测试自证干净更省心。
 *
 * <p><b>清哪些、不清哪些</b>：
 * <ul>
 *   <li><b>清</b>：W12 新增的业务表（配送、库存、券、积分、预约…），
 *       这些表中的数据完全由测试产生，清掉不影响基础演示数据</li>
 *   <li><b>不清</b>：16 张基础表（user/dish/orders…），那是演示数据的根，
 *       清掉会让所有老测试全红。老测试自己会用唯一键错开，不需要清</li>
 * </ul>
 *
 * <p><b>为什么用 JdbcTemplate 直接删而不是调 Service</b>：
 * 调 Service 会触发审计切面、缓存失效、WebSocket 推送等副作用，
 * 清数据这种操作应该尽量「无声」。
 */
@Component
public class TestDataCleaner {

    private final org.springframework.context.ApplicationContext ctx;

    /**
     * 同样不直接注入 JdbcTemplate：纯计算测试（没有数据源）也会加载到
     * 这个 bean，直接注入会让那些测试的上下文启动失败。
     */
    @Autowired
    public TestDataCleaner(org.springframework.context.ApplicationContext ctx) {
        this.ctx = ctx;
    }

    private JdbcTemplate jdbc() {
        return ctx.getBean(JdbcTemplate.class);
    }

    /**
     * 清空 W12 新增的业务表。
     *
     * <p>顺序按外键依赖从子到父（虽然本项目没用物理外键，
     * 但保持这个习惯，将来加外键时不用改）。
     */
    public void cleanExtensionTables() {
        // 配送：位置 → 任务 → 骑手
        truncate("rider_location");
        truncate("delivery_task");
        truncate("rider");

        // 营销：核销流水 → 券 → 模板
        truncate("coupon_use_record");
        truncate("coupon");
        truncate("coupon_template");

        // 会员：流水 → 账户；等级规则保留（是配置数据，删了要重新初始化）
        truncate("user_points_log");
        truncate("user_points");

        // 库存
        //
        // dish_stock 清空后，下一次 getOrInit 会按「不限量」重建 —— 这是对的默认值。
        // 但有个时序坑：如果某个测试类在 @BeforeEach 里清表、接着在同一方法内
        // 连下多单，中间设过的限量会一直累积到方法结束。
        // 所以除了清表，还要显式把所有菜品重置为不限量（total_stock=0）。
        truncate("stock_soldout_record");
        truncate("dish_stock");
        resetAllDishStockToUnlimited();

        // 预约与互动
        truncate("reservation");
        truncate("user_favorite");
        truncate("user_browse_history");
        truncate("notification");

        // 财务
        truncate("refund_record");
        truncate("daily_reconciliation");

        // 孤儿数据：属于已删除用户的订单会让新用户「继承」历史单
        cleanOrphanOrders();
    }

    /**
     * 只清与「某个前缀」相关的数据。
     *
     * <p>用于需要保留其他测试成果的场景。当前实现比较粗（按手机号前缀），
     * 够用即可 —— 精确到行级会让调用方写一堆条件，收益不大。
     */
    public void cleanRidersByPhonePrefix(String prefix) {
        jdbc().update("DELETE FROM rider_location WHERE rider_id IN "
                + "(SELECT id FROM rider WHERE phone LIKE ?)", prefix + "%");
        jdbc().update("DELETE FROM delivery_task WHERE rider_id IN "
                + "(SELECT id FROM rider WHERE phone LIKE ?)", prefix + "%");
        jdbc().update("DELETE FROM rider WHERE phone LIKE ?", prefix + "%");
    }

    /**
     * 把所有菜品的今日库存重置为「不限量」。
     *
     * <p>为什么需要：{@code dish_stock} 清空后由 {@code getOrInit} 按需重建，
     * 重建时的默认值确实是不限量。但测试里可能存在「先设限量、再下单」
     * 的组合，那些行一旦建出来就带着限量值。这个方法把已存在的行统一改回 0，
     * 保证「清场后所有菜都能随便买」。
     *
     * <p>不删行只改值：删行会让并发下的 getOrInit 重新竞争建行，
     * 反而增加死锁概率。
     */
    public int resetAllDishStockToUnlimited() {
        try {
            return jdbc().update("UPDATE dish_stock SET total_stock = 0, sold_count = 0, soldout = 0");
        } catch (Exception e) {
            System.err.println("[TestDataCleaner] 重置库存失败: " + e.getMessage());
            return 0;
        }
    }

    /**
     * 清掉「用户已经不存在的孤儿订单」。
     *
     * <p><b>这个方法是为解决一个真实踩坑而加的</b>：
     * 某些测试会删掉自己造的用户（为了不污染库），但没删它名下的订单。
     * 于是 orders 里留着一批 user_id 指向已不存在用户的记录。
     * 之后新用户注册时，MySQL 自增可能<strong>复用</strong>了那些旧 id
     * （用户表被 DELETE 过、自增没重置），新用户「凭空多出」几笔历史订单 ——
     * 表现为「全新手机号的用户，区间之前居然有 2 单」，而查库看不出问题。
     *
     * <p>这类脏数据不会自己消失，只会让后续测试越来越难跑。
     * 每次清场时顺手扫一遍，能保证库回到「订单都能找到主人」的一致状态。
     */
    public int cleanOrphanOrders() {
        int details = 0;
        int payments = 0;
        int orders = 0;
        try {
            details = jdbc().update("DELETE FROM order_detail WHERE order_id IN "
                    + "(SELECT id FROM orders o WHERE NOT EXISTS "
                    + "(SELECT 1 FROM user u WHERE u.id = o.user_id))");
        } catch (Exception e) {
            System.err.println("[TestDataCleaner] 清孤儿明细失败: " + e.getMessage());
        }
        try {
            payments = jdbc().update("DELETE FROM payment_record WHERE order_id IN "
                    + "(SELECT id FROM orders o WHERE NOT EXISTS "
                    + "(SELECT 1 FROM user u WHERE u.id = o.user_id))");
        } catch (Exception e) {
            System.err.println("[TestDataCleaner] 清孤儿流水失败: " + e.getMessage());
        }
        try {
            orders = jdbc().update("DELETE FROM orders o WHERE NOT EXISTS "
                    + "(SELECT 1 FROM user u WHERE u.id = o.user_id)");
        } catch (Exception e) {
            System.err.println("[TestDataCleaner] 清孤儿订单失败: " + e.getMessage());
        }
        return orders + payments + details;
    }

    /** 清掉所有「已派单但订单已不存在」的孤儿配送任务。 */
    public int cleanOrphanDeliveryTasks() {
        return jdbc().update("DELETE FROM delivery_task WHERE order_id NOT IN (SELECT id FROM orders)");
    }

    /**
     * 清表。
     *
     * <p>先 DELETE 再重置自增：TRUNCATE 会隐式提交，在某些事务场景下会卡住，
     * 而且 TRUNCATE 需要 DROP 权限。用 DELETE + ALTER 更稳。
     */
    private void truncate(String table) {
        try {
            jdbc().update("DELETE FROM `" + table + "`");
            jdbc().update("ALTER TABLE `" + table + "` AUTO_INCREMENT = 1");
        } catch (Exception e) {
            // 表不存在（比如某人只跑了 schema.sql 没跑 extension）时不该让测试崩，
            // 打个日志继续 —— 缺表会在真正的用例里以更明确的方式暴露
            System.err.println("[TestDataCleaner] 清理 " + table + " 失败（可能表不存在）: " + e.getMessage());
        }
    }
}
