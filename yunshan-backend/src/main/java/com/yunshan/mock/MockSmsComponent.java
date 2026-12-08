package com.yunshan.mock;

import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.common.util.MaskUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 模拟短信组件：不发真实短信，验证码固定 1234，只在日志里留痕（手机号脱敏）。
 *
 * <p><b>为什么还加了时效与一次性消费</b>：固定码是演示需要（答辩时不能真发短信），
 * 但「固定码 + 永不过期 + 可重复使用」等于把登录后台完全敞开——任何人知道手机号就能进。
 * 折中做法：码仍然固定 1234，但
 * <ul>
 *   <li><b>5 分钟过期</b>：必须先调一次 {@code /auth/sms-code} 取码，过期要重新取；</li>
 *   <li><b>用后失效</b>：登录成功后这张码作废，不能拿同一次取码反复登录。</li>
 * </ul>
 *
 * <p>这让它更像真实短信流程（取码 → 登录一次），演示脚本不受影响（点一下"获取验证码"就行）。
 *
 * <p><b>{@code yunshan.sms.require-issue}</b>（默认 true）控制是否强制「先取码」。
 * 集成测试要反复登录不同手机号，逐个补取码步骤会让 18 处测试写法都变脆弱；
 * 因此测试画像里把它关掉，生产/演示画像保持强制。这不是"测试绕过安全"，
 * 而是把「本地能否免取码」做成显式配置项，默认安全、按需放宽。
 */
@Component
public class MockSmsComponent {

    private static final Logger log = LoggerFactory.getLogger(MockSmsComponent.class);

    /** 演示环境固定验证码，接口返回也用它，避免看日志。 */
    public static final String FIXED_CODE = "1234";

    /** 有效期 5 分钟，与真实短信服务的主流有效期一致。 */
    private static final long TTL_MILLIS = 5 * 60 * 1000L;

    /** phone → 过期时间戳。只存过期时间，因为码本身是固定的。 */
    private final Map<String, Long> issued = new ConcurrentHashMap<>();

    /**
     * 是否要求「必须先取码」。
     * <p>默认 true（安全侧）；集成测试画像设为 false，免得 18 处登录调用都要补一步取码。
     */
    private final boolean requireIssue;

    public MockSmsComponent(@Value("${yunshan.sms.require-issue:true}") boolean requireIssue) {
        this.requireIssue = requireIssue;
    }

    /**
     * 下发验证码：登记 5 分钟有效期。
     *
     * @return 固定码 1234（演示环境直接回给前端）
     */
    public String sendCode(String phone) {
        if (phone == null || phone.trim().isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "手机号不能为空");
        }
        String key = phone.trim();
        issued.put(key, System.currentTimeMillis() + TTL_MILLIS);
        log.info("模拟发送验证码 phone={} code={} 有效期={}分钟",
                MaskUtils.maskPhone(key), FIXED_CODE, TTL_MILLIS / 60000);
        return FIXED_CODE;
    }

    /**
     * 校验并消费验证码。
     *
     * <p>三种失败各有明确文案，因为「验证码错」和「没取过码」对用户是完全不同的处境：
     * 前者是手滑，后者是漏了一步。
     *
     * @return true 表示校验通过且已消费（同一张码不能再用第二次）
     */
    public boolean verify(String phone, String code) {
        if (phone == null || phone.trim().isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "手机号不能为空");
        }
        if (code == null || code.trim().isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "请填写验证码");
        }
        String key = phone.trim();

        // 不强制取码的画像（集成测试）：只要码对就放行，但仍然消费已发的码
        if (!requireIssue) {
            issued.remove(key);
            return FIXED_CODE.equals(code.trim());
        }

        Long expireAt = issued.get(key);
        if (expireAt == null) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "请先获取验证码再登录");
        }
        if (System.currentTimeMillis() > expireAt) {
            issued.remove(key);
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "验证码已过期，请重新获取");
        }
        if (!FIXED_CODE.equals(code.trim())) {
            // 码错不消费：否则手滑输错一次就得重新取码，体验太差
            return false;
        }
        // 校验通过 → 立刻作废，防止重放
        issued.remove(key);
        return true;
    }
}
