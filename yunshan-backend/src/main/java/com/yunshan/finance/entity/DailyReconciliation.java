package com.yunshan.finance.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 日对账（一天一行，{@code uk_recon_date} 保证唯一）。
 *
 * <p><b>为什么要把每天的汇总"冻"下来，而不是每次现算</b>：
 * <ol>
 *   <li>报表口径会变（新增券字段、新增积分字段、退款归属调整）。历史某天的营收如果每次都现算，
 *       口径一改，去年的报表跟着变——财务没法交差，也没法解释「上个月为什么变了」。</li>
 *   <li>封账（{@code locked=1}）是会计上的硬要求：这个月的账已经报了，任何人不能再动。</li>
 *   <li>每天一行的表很小，存下来的成本远低于口径漂移的代价。</li>
 * </ol>
 *
 * <p><b>口径约定（改动前先看这段）</b>：
 * <ul>
 *   <li><b>收款</b>按 {@code payment_record.pay_time} 归天 —— 钱哪天到账算哪天；</li>
 *   <li><b>退款</b>按 {@code refund_record.create_time} 归天 —— 钱哪天流出算哪天；</li>
 *   <li><b>净收入 = 收款 - 退款</b>，所以它等于「这一天账上净流入多少」，能和流水对上。
 *       如果改成「退款冲回原下单日」，跨天退款就得回头去改历史对账，一封账就改不动——
 *       这是不可接受的，所以不这么做。</li>
 *   <li><b>订单总数</b>按 {@code orders.order_time} 归天，统计全部状态（含待付款与已取消），
 *       因为它衡量的是「这天有多少人下单」，不是「这天收多少钱」。</li>
 * </ul>
 * 收款口径和订单表口径不是一回事，{@code ReconciliationService#verify} 就是用来把两者的
 * 差额摊开给人看的。
 */
@Data
@TableName("daily_reconciliation")
public class DailyReconciliation {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 业务日期。{@code uk_recon_date} 的载体。 */
    private LocalDate bizDate;

    /** 当天全部状态的订单数（含待付款、已取消）——衡量单量，不衡量钱。 */
    private Integer orderCount;

    /** 当天支付成功的笔数（来自 payment_record），客单价的分母。 */
    private Integer paidCount;

    /** 当天退款笔数。 */
    private Integer refundCount;

    /** 当天收款总额（payment_record.status=1 的 SUM）。 */
    private BigDecimal grossAmount;

    /** 当天退款总额。 */
    private BigDecimal refundAmount;

    /** 净收入 = 收款 - 退款。允许为负：当天退款大于当天收款是正常业务。 */
    private BigDecimal netAmount;

    /** 当天订单的券抵扣合计。单列出来是为了回答「让利多少」，不并进净收入。 */
    private BigDecimal couponAmount;

    /** 客单价 = 收款 / 支付笔数。支付笔数为 0 时记 0.00，不记 NULL。 */
    private BigDecimal avgTicket;

    /**
     * 是否已封账。1 已封账 —— <b>封账后一律不许重算</b>。
     *
     * <p>所有重算 SQL 都带 {@code AND locked = 0} 条件，由数据库而不是应用层来保证这件事：
     * 应用层的「先查 locked 再更新」在两个人同时操作时挡不住。
     */
    private Integer locked;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
