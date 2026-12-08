package com.yunshan.shop;

import com.yunshan.common.constant.OrderStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 状态机基线测试：锁住 7 态与转移矩阵，防止后续实现悄悄放宽（红线：状态单向流转）。
 */
class ShopOrderStateTest {

    @Test
    @DisplayName("7 个状态齐全且名称唯一")
    void shouldHaveSevenStates() {
        assertEquals(7, OrderStatus.allNames().size());
        assertEquals("待付款", OrderStatus.nameOf(OrderStatus.PENDING_PAY));
        assertEquals("待接单", OrderStatus.nameOf(OrderStatus.PENDING_ACCEPT));
        assertEquals("已接单", OrderStatus.nameOf(OrderStatus.ACCEPTED));
        assertEquals("派送中", OrderStatus.nameOf(OrderStatus.DELIVERING));
        assertEquals("已完成", OrderStatus.nameOf(OrderStatus.COMPLETED));
        assertEquals("已取消", OrderStatus.nameOf(OrderStatus.CANCELLED));
        assertEquals("已退款", OrderStatus.nameOf(OrderStatus.REFUNDED));
    }

    @Test
    @DisplayName("合法流转：1→2→3→4→5，以及 1→6、2/3/4→7")
    void shouldAllowLegalTransitions() {
        assertTrue(OrderStatus.canTransfer(1, 2));
        assertTrue(OrderStatus.canTransfer(1, 6));
        assertTrue(OrderStatus.canTransfer(2, 3));
        assertTrue(OrderStatus.canTransfer(2, 7));
        assertTrue(OrderStatus.canTransfer(3, 4));
        assertTrue(OrderStatus.canTransfer(3, 7));
        assertTrue(OrderStatus.canTransfer(4, 5));
        assertTrue(OrderStatus.canTransfer(4, 7));
    }

    @Test
    @DisplayName("非法流转必须被拒绝：跳级、回退、终态再出发")
    void shouldRejectIllegalTransitions() {
        assertFalse(OrderStatus.canTransfer(1, 3), "1 不能跳过支付直接接单");
        assertFalse(OrderStatus.canTransfer(1, 5), "1 不能跳过全流程完成");
        assertFalse(OrderStatus.canTransfer(3, 2), "不允许状态回退");
        assertFalse(OrderStatus.canTransfer(5, 7), "已完成不能退款（走售后流程，不在本矩阵）");
        assertFalse(OrderStatus.canTransfer(6, 1), "已取消不能复活");
        assertFalse(OrderStatus.canTransfer(7, 2), "已退款不能回到待接单");
    }

    @Test
    @DisplayName("终态不可再流转")
    void finalStatesShouldHaveNoOutgoing() {
        int[] finals = {OrderStatus.COMPLETED, OrderStatus.CANCELLED, OrderStatus.REFUNDED};
        for (int from : finals) {
            assertTrue(OrderStatus.isFinal(from));
            for (int to = 1; to <= 7; to++) {
                assertFalse(OrderStatus.canTransfer(from, to), from + " 是终态，不应能转到 " + to);
            }
        }
    }

    @Test
    @DisplayName("非法状态值不参与流转")
    void invalidStatusShouldBeRejected() {
        assertFalse(OrderStatus.isValid(0));
        assertFalse(OrderStatus.isValid(8));
        assertTrue(OrderStatus.isValid(1));
        assertEquals("未知状态(9)", OrderStatus.nameOf(9));
    }
}
