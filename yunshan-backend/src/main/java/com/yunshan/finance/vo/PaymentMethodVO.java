package com.yunshan.finance.vo;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 支付方式分布的一项。
 *
 * <p>{@code payMethodText} 由后端翻译（1 模拟微信 / 2 模拟余额）。
 * 翻译放在后端而不是前端，原因是这个枚举值和 {@code payment_record.pay_method}
 * 是同一个口径，将来加第三种支付方式时只需要改后端一处。
 *
 * <p>数据来自支付流水而非订单：订单上的 pay_method 是「用户选的」，
 * 流水上的才是「这笔钱真的走通了」。失败的支付不进分布，
 * 否则会出现「余额支付占 40%，实际到账只有 30%」的对不上的情况。
 */
@Data
public class PaymentMethodVO {

    /** 1 模拟微信 / 2 模拟余额。 */
    private Integer payMethod;

    /** 支付方式中文名。 */
    private String payMethodText;

    /** 该支付方式的成功笔数。 */
    private Integer orderCount;

    /** 该支付方式的收款金额。 */
    private BigDecimal amount;

    /** 占区间收款总额的百分比，0-100，保留一位小数。 */
    private BigDecimal percent;
}
