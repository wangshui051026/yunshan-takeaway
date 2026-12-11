package com.yunshan.finance.dto;

import lombok.Data;

import javax.validation.constraints.NotNull;
import javax.validation.constraints.Size;

/**
 * 退款申请入参。
 *
 * <p><b>为什么这里没有 amount 字段</b>：本项目<b>只退全款</b>，金额由后端从
 * {@code payment_record} 查实际收款额算出来。让前端传金额意味着「退多少钱」这个
 * 最敏感的数字由客户端决定——一个被改过的请求就能把 100 元的单退成 1000 元。
 * 金额只信后端（红线第 1 条）在这里的落地方式就是<b>索性不接收这个参数</b>。
 *
 * <p>部分退款需要「一单多行流水 + 每次校验剩余可退额」，那会把
 * {@code uk_refund_order} 这个「一单只退一次」的保护直接作废，整个防重模型要重做。
 * 当前业务（拒单、餐没做出来、送不到）全是全额退，不值得为它换掉防重模型。
 *
 * <p><b>operatorType / operatorId 同样不在入参里</b>：它们来自登录令牌，
 * 由 Controller 从 {@code @RequestAttribute} 取。前端能自报"我是后台操作员"，
 * 审计日志就失去了意义——出了问题查不出是谁操作的。
 */
@Data
public class RefundApplyDTO {

    /**
     * 要退款的订单 id。
     *
     * <p>必填；订单是否存在、状态是否可退，由 Service 逐条校验并给出具体原因，
     * 不在这里做 {@code @Min(1)} 之类的形式校验——那类校验给出的提示
     * （"订单 id 必须大于 0"）对操作员毫无帮助。
     */
    @NotNull(message = "请指定要退款的订单")
    private Long orderId;

    /**
     * 退款原因。
     *
     * <p>不设 {@code @NotBlank}：紧急情况下（顾客在门口等着）操作员先点退款再说原因是
     * 常见做法，卡住不让他退的代价大于原因写不清的代价。为空时 Service 会补一个
     * 默认原因，保证流水里永远有可读的文字。
     *
     * <p>上限 255 与 {@code refund_record.reason} 的列宽一致：超长在数据库层会被截断
     * 或报错，不如在入参处就挡住并给出可读提示。
     */
    @Size(max = 255, message = "退款原因最多 255 个字")
    private String reason;
}
