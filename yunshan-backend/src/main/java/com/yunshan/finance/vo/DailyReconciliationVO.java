package com.yunshan.finance.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 日对账展示对象：一天一行 + <b>差异提示</b>。
 *
 * <p>财务看这张表只想确认两件事：①这天的数字对不对得上；②这天的账能不能再动。
 * 所以除了六个金额/单量字段，还有两组字段专门回答这两个问题：
 * <ul>
 *   <li>{@code locked / lockedText}：这天的账现在能不能重算；</li>
 *   <li>{@code diffMessages / diffCount}：重算一遍当场发现的不一致（见
 *       {@code ReconciliationService#verify}）。</li>
 * </ul>
 *
 * <p><b>为什么差异用 {@code List<String>} 而不是一堆 boolean</b>：
 * 「差 12.00 元」和「差 0.01 元」的处理方式完全不同，前者要查流水、后者多半是四舍五入，
 * 只给一个 {@code hasDiff=true} 等于让财务自己去猜。
 */
@Data
public class DailyReconciliationVO {

    private LocalDate bizDate;

    /** 当天全部状态的订单数（含待付款、已取消）。 */
    private Integer orderCount;

    /** 当天支付成功笔数。 */
    private Integer paidCount;

    /** 当天退款笔数。 */
    private Integer refundCount;

    /** 收款总额（payment_record 实际到账）。 */
    private BigDecimal grossAmount;

    /** 退款总额。 */
    private BigDecimal refundAmount;

    /** 净收入 = 收款 - 退款。允许为负。 */
    private BigDecimal netAmount;

    /** 券抵扣总额（只算成交单）。 */
    private BigDecimal couponAmount;

    /** 客单价 = 收款 / 支付笔数；笔数为 0 时为 0.00。 */
    private BigDecimal avgTicket;

    /** 0 未封账 / 1 已封账。 */
    private Integer locked;

    /** 封账状态中文，直接可展示。 */
    private String lockedText;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    /** 差异条目（为空表示核对一致）。 */
    private List<String> diffMessages = new ArrayList<>();

    /** 差异条数，前端用来决定标不标红；等于 {@code diffMessages.size()}。 */
    private Integer diffCount = 0;

    /** 是否有差异。与 {@code diffCount > 0} 等价，单独给一个字段省掉前端判断。 */
    private Boolean hasDiff = Boolean.FALSE;

    /**
     * 重算后的实际值（仅核对接口返回时填充，列表查询时为 null）。
     *
     * <p>放在这里而不是另开一个「核对结果」VO：财务看差异时的下一个动作永远是
     * 「那实际是多少」，两个对象意味着两次请求和一次人工对照。
     */
    private ActualSnapshot actual;

    /** 实时重算出来的真实数字，用于与冻结的 {@code daily_reconciliation} 行对照。 */
    @Data
    public static class ActualSnapshot {
        private Integer orderCount;
        private Integer paidCount;
        private Integer refundCount;
        private BigDecimal grossAmount;
        private BigDecimal refundAmount;
        private BigDecimal netAmount;
        private BigDecimal couponAmount;
        private BigDecimal avgTicket;
    }
}
