package com.yunshan.finance.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 退款记录展示对象。
 *
 * <p><b>为什么退款列表要单独一个 VO，不直接返回实体</b>：
 * <ol>
 *   <li>实体上是 {@code operatorType} 这种数字，前端每次都要自己翻译成「商家/后台/系统」——
 *       三端三份翻译代码，迟早有一端翻错。这里一次性给出 {@code operatorTypeText}。</li>
 *   <li>{@code amount} 用 BigDecimal 原样出，前端做减法/比较时不会退化成 double。</li>
 * </ol>
 */
@Data
public class RefundRecordVO {

    private Long id;

    private Long orderId;

    private String orderNumber;

    /** 退款金额（全额退款，等于该单的实际收款额）。 */
    private BigDecimal amount;

    /** 退款原因；操作员未填写时由后端补默认文案，不会是空。 */
    private String reason;

    private Integer operatorType;

    /** 操作方中文名，直接可展示。 */
    private String operatorTypeText;

    private Long operatorId;

    /** 退款单号，财务凭证号，顾客投诉时用它反查。 */
    private String refundNo;

    private LocalDateTime createTime;
}
