package com.yunshan.mock;

import com.yunshan.common.exception.BusinessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 验证码的时效与一次性消费（W7，security-review S3 的落地）。
 *
 * <p>这是纯单元测试，不走 HTTP：验证的是组件自己的行为契约。
 * 之所以值得单独测，是因为「固定码」很容易让人以为它只是个占位实现 ——
 * 但它现在实际承担着「别人知道手机号就能登进你账户」这条风险的闸门。
 */
class MockSmsComponentTest {

    /** 生产画像：必须先把码换出来。 */
    private MockSmsComponent strict() {
        return new MockSmsComponent(true);
    }

    /** dev/测试画像：不强制取码（只为让 18 处集成测试登录不被拖累）。 */
    private MockSmsComponent lenient() {
        return new MockSmsComponent(false);
    }

    @Test
    @DisplayName("没取过码就登录：明确拒绝，并告诉用户去取码")
    void rejectWhenNeverIssued() {
        BusinessException e = assertThrows(BusinessException.class,
                () -> strict().verify("13800138000", "1234"));
        assertTrue(e.getMessage().contains("请先获取验证码"), "实际：" + e.getMessage());
    }

    @Test
    @DisplayName("取码后能登录；同一张码不能再用第二次")
    void codeIsSingleUse() {
        MockSmsComponent sms = strict();
        assertEquals("1234", sms.sendCode("13800138000"));

        assertTrue(sms.verify("13800138000", "1234"), "第一次应通过");

        // 第二次：码已被消费，等同于「没取过码」
        BusinessException e = assertThrows(BusinessException.class,
                () -> sms.verify("13800138000", "1234"));
        assertTrue(e.getMessage().contains("请先获取验证码"),
                "重放必须被拒，实际：" + e.getMessage());
    }

    @Test
    @DisplayName("码错不消费：手滑输错一次还能继续用同一张码")
    void wrongCodeDoesNotConsume() {
        MockSmsComponent sms = strict();
        sms.sendCode("13800138000");

        assertTrue(!sms.verify("13800138000", "9999"), "错码返回 false");
        // 关键：错码之后码仍然有效，否则用户输错一次就得重新取码
        assertTrue(sms.verify("13800138000", "1234"), "错码不应作废这张码");
    }

    @Test
    @DisplayName("过期即失效：把过期时间改到过去，再验就要求重取")
    void expiredCodeRejected() throws Exception {
        MockSmsComponent sms = strict();
        sms.sendCode("13800138000");

        // 直接把登记的过期时间改成 1 毫秒前
        Field f = MockSmsComponent.class.getDeclaredField("issued");
        f.setAccessible(true);
        @SuppressWarnings("unchecked")
        Map<String, Long> issued = (Map<String, Long>) f.get(sms);
        issued.put("13800138000", System.currentTimeMillis() - 1);

        BusinessException e = assertThrows(BusinessException.class,
                () -> sms.verify("13800138000", "1234"));
        assertTrue(e.getMessage().contains("已过期"), "实际：" + e.getMessage());
    }

    @Test
    @DisplayName("不同手机号的码互不影响")
    void perPhoneIsolation() {
        MockSmsComponent sms = strict();
        sms.sendCode("13800138000");

        // 另一个号没取过码 → 被拒（不能借用别人的取码状态）
        BusinessException e = assertThrows(BusinessException.class,
                () -> sms.verify("13900139000", "1234"));
        assertTrue(e.getMessage().contains("请先获取验证码"));

        // 原来那个号仍然有效
        assertTrue(sms.verify("13800138000", "1234"));
    }

    @Test
    @DisplayName("参数校验：空手机号 / 空验证码给明确提示，不抛 NPE")
    void nullSafe() {
        MockSmsComponent sms = strict();
        assertThrows(BusinessException.class, () -> sms.sendCode(null));
        assertThrows(BusinessException.class, () -> sms.sendCode("  "));
        assertThrows(BusinessException.class, () -> sms.verify(null, "1234"));
        assertThrows(BusinessException.class, () -> sms.verify("13800138000", null));
        assertThrows(BusinessException.class, () -> sms.verify("13800138000", ""));
    }

    @Test
    @DisplayName("放宽画像（dev/测试）：不强制取码，但码仍要对")
    void lenientProfileStillChecksCode() {
        MockSmsComponent sms = lenient();
        assertTrue(sms.verify("13800138000", "1234"), "漏取码也放行");
        assertTrue(!sms.verify("13800138000", "0000"), "但码必须对");
    }
}
