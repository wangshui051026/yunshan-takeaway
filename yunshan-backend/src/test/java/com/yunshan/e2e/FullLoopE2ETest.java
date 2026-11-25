package com.yunshan.e2e;

import com.yunshan.common.constant.OrderStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 端到端冒烟基线（W0 出口）。
 *
 * <p>W0 阶段业务代码尚未落地，这里锁的是"地基"：应用能起、库能连、15 张表就位、
 * 演示数据覆盖三分支订单、7 态矩阵可用。
 *
 * <p>TODO(W1)：补完「下单 → 支付 → 接单 → 派送 → 完成」真实链路，本类改为真实 HTTP 调用闭环。
 */
@SpringBootTest
class FullLoopE2ETest {

    private static final List<String> EXPECTED_TABLES = Arrays.asList(
            "user", "address_book", "shopping_cart",
            "employee", "category", "dish", "dish_flavor", "setmeal", "setmeal_dish", "shop_config",
            "orders", "order_detail",
            "payment_record",
            "admin", "operation_log");

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    @DisplayName("应用上下文启动成功，数据源可用")
    void contextLoadsWithDatasource() {
        assertNotNull(jdbcTemplate, "JdbcTemplate 未注入，数据源配置有问题");
        String version = jdbcTemplate.queryForObject("SELECT VERSION()", String.class);
        assertNotNull(version);
        assertTrue(version.startsWith("8."), "MySQL 版本应为 8.x，实际 " + version);
    }

    @Test
    @DisplayName("15 张表全部就位，且无多余表")
    void shouldHaveExactlyFifteenTables() {
        List<String> actual = jdbcTemplate.queryForList(
                "SELECT table_name FROM information_schema.tables WHERE table_schema = DATABASE()",
                String.class);
        Set<String> actualSet = new HashSet<>();
        for (String name : actual) {
            actualSet.add(name.toLowerCase());
        }
        assertEquals(15, actualSet.size(), "表数量应为 15，实际 " + actualSet);

        for (String expected : EXPECTED_TABLES) {
            assertTrue(actualSet.contains(expected), "缺少表: " + expected);
        }
    }

    @Test
    @DisplayName("金额列为 DECIMAL(10,2)，杜绝浮点算钱")
    void moneyColumnsShouldBeDecimal() {
        List<String> columns = jdbcTemplate.queryForList(
                "SELECT CONCAT(table_name, '.', column_name, ':', column_type) "
                        + "FROM information_schema.columns WHERE table_schema = DATABASE() "
                        + "AND column_name IN ('amount', 'price')",
                String.class);
        assertEquals(7, columns.size(), "金额列应有 7 个：orders.amount/order_detail.amount/"
                + "payment_record.amount/shopping_cart.amount/dish.price/setmeal.price/setmeal_dish.price，实际 " + columns);
        for (String column : columns) {
            assertTrue(column.endsWith("decimal(10,2)"), "金额列必须是 DECIMAL(10,2)：" + column);
        }
    }

    @Test
    @DisplayName("演示数据覆盖三分支订单：待付款 / 待接单 / 已完成")
    void demoOrdersShouldCoverThreeBranches() {
        Integer pendingPay = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM orders WHERE status = ?", Integer.class, OrderStatus.PENDING_PAY);
        Integer pendingAccept = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM orders WHERE status = ?", Integer.class, OrderStatus.PENDING_ACCEPT);
        Integer completed = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM orders WHERE status = ?", Integer.class, OrderStatus.COMPLETED);

        assertTrue(pendingPay != null && pendingPay > 0, "缺少待付款订单");
        assertTrue(pendingAccept != null && pendingAccept > 0, "缺少待接单订单");
        assertTrue(completed != null && completed > 0, "缺少已完成订单");
    }

    @Test
    @DisplayName("菜品演示数据集约 20 条，且都关联到有效分类")
    void demoDishesShouldBeSane() {
        Integer dishCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM dish", Integer.class);
        Integer orphanCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM dish d LEFT JOIN category c ON d.category_id = c.id WHERE c.id IS NULL",
                Integer.class);
        assertTrue(dishCount != null && dishCount >= 20, "菜品应约 20 条，实际 " + dishCount);
        assertEquals(0, orphanCount == null ? -1 : orphanCount.intValue(), "存在未关联分类的菜品");
    }

    @Test
    @DisplayName("账号口令为 BCrypt 密文，不是明文")
    void passwordsShouldBeHashed() {
        String employeePwd = jdbcTemplate.queryForObject(
                "SELECT password FROM employee WHERE username = 'shop01'", String.class);
        String adminPwd = jdbcTemplate.queryForObject(
                "SELECT password FROM admin WHERE username = 'admin'", String.class);
        assertNotNull(employeePwd);
        assertNotNull(adminPwd);
        assertTrue(employeePwd.startsWith("$2a$"), "商家口令应为 BCrypt 密文");
        assertTrue(adminPwd.startsWith("$2a$"), "后台口令应为 BCrypt 密文");
    }
}
