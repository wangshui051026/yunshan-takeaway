package com.yunshan.mock;

import com.yunshan.common.util.MaskUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 模拟短信组件：不发真实短信，固定验证码 1234，只在日志里留痕（手机号脱敏）。
 */
@Component
public class MockSmsComponent {

    private static final Logger log = LoggerFactory.getLogger(MockSmsComponent.class);

    /** 演示环境固定验证码，接口返回也用它，避免看日志。 */
    public static final String FIXED_CODE = "1234";

    public String sendCode(String phone) {
        log.info("模拟发送验证码 phone={} code={}", MaskUtils.maskPhone(phone), FIXED_CODE);
        return FIXED_CODE;
    }

    public boolean verify(String phone, String code) {
        return FIXED_CODE.equals(code);
    }
}
