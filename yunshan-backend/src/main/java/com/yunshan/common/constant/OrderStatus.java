package com.yunshan.common.constant;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * 订单 7 态常量与转移矩阵（唯一口径）。
 *
 * <p>任何状态流转都必须：先 {@link #canTransfer(int, int)} 校验，再用条件更新
 * {@code UPDATE orders SET status=? WHERE id=? AND status=<期望态>} 落地，禁止跳级与回退。
 */
public final class OrderStatus {

    /** 1 待付款：已下单未支付，超时 15 分钟自动取消。 */
    public static final int PENDING_PAY = 1;
    /** 2 待接单：支付成功，等待商家接单。 */
    public static final int PENDING_ACCEPT = 2;
    /** 3 已接单：商家已接单，待派送。 */
    public static final int ACCEPTED = 3;
    /** 4 派送中：骑手已取餐。 */
    public static final int DELIVERING = 4;
    /** 5 已完成：送达并确认完成（终态）。 */
    public static final int COMPLETED = 5;
    /** 6 已取消：未支付取消（终态）。 */
    public static final int CANCELLED = 6;
    /** 7 已退款：已支付后取消或商家拒单（终态）。 */
    public static final int REFUNDED = 7;

    private static final Map<Integer, String> NAMES;
    private static final Map<Integer, Set<Integer>> ALLOWED;
    private static final Set<Integer> FINAL_STATES;

    static {
        Map<Integer, String> names = new HashMap<>();
        names.put(PENDING_PAY, "待付款");
        names.put(PENDING_ACCEPT, "待接单");
        names.put(ACCEPTED, "已接单");
        names.put(DELIVERING, "派送中");
        names.put(COMPLETED, "已完成");
        names.put(CANCELLED, "已取消");
        names.put(REFUNDED, "已退款");
        NAMES = Collections.unmodifiableMap(names);

        Map<Integer, Set<Integer>> allowed = new HashMap<>();
        allowed.put(PENDING_PAY, setOf(PENDING_ACCEPT, CANCELLED));
        allowed.put(PENDING_ACCEPT, setOf(ACCEPTED, REFUNDED));
        allowed.put(ACCEPTED, setOf(DELIVERING, REFUNDED));
        allowed.put(DELIVERING, setOf(COMPLETED, REFUNDED));
        allowed.put(COMPLETED, Collections.<Integer>emptySet());
        allowed.put(CANCELLED, Collections.<Integer>emptySet());
        allowed.put(REFUNDED, Collections.<Integer>emptySet());
        ALLOWED = Collections.unmodifiableMap(allowed);

        FINAL_STATES = Collections.unmodifiableSet(setOf(COMPLETED, CANCELLED, REFUNDED));
    }

    private OrderStatus() {
    }

    private static Set<Integer> setOf(Integer... values) {
        Set<Integer> set = new HashSet<>();
        Collections.addAll(set, values);
        return set;
    }

    public static boolean isValid(int status) {
        return NAMES.containsKey(status);
    }

    /** 唯一的状态转移判定入口；不允许从终态再出发。 */
    public static boolean canTransfer(int from, int to) {
        Set<Integer> targets = ALLOWED.get(from);
        return targets != null && targets.contains(to);
    }

    public static boolean isFinal(int status) {
        return FINAL_STATES.contains(status);
    }

    /**
     * 取状态中文名。
     *
     * <p>参数是 {@code Integer} 而不是 {@code int}：调用方手里常常是实体上的可空字段，
     * 传 {@code null} 时如果按 {@code int} 拆箱会抛 NPE —— 而「取一个状态名」失败
     * 绝不该把整个接口打成 500。null 按未知状态处理。
     */
    public static String nameOf(Integer status) {
        if (status == null) {
            return "未知状态(空)";
        }
        String name = NAMES.get(status);
        return name == null ? "未知状态(" + status + ")" : name;
    }

    public static Map<Integer, String> allNames() {
        return NAMES;
    }
}
