package com.yunshan.member.dto;

import lombok.Data;

import javax.validation.constraints.Min;
import javax.validation.constraints.NotNull;

/**
 * 积分兑换入参。
 *
 * <p>两种兑换形态都留了口：{@code optionId} 是「换固定档位的券」（一期主用法），
 * {@code points} 是「指定消耗多少积分」（二期做自由兑换时用）。
 * 校验上只要求<b>二者至少有一个</b>，由 Service 兜住这个组合规则 ——
 * 单纯两个字段各自 {@code @NotNull} 会把两种合法用法都判死。
 *
 * <p>兑换成功后真正的发券动作交给 {@code PointsCouponGateway}，
 * 本模块只负责扣分与留痕。
 */
@Data
public class PointsRedeemDTO {

    /** 可兑换项 id，对应 {@code PointsRedeemService#listOptions()} 返回的 id。 */
    @Min(value = 1, message = "兑换项不存在，请刷新后重试")
    private Long optionId;

    /** 自由兑换消耗积分数（二期）。与 optionId 二选一。 */
    @Min(value = 1, message = "兑换积分必须大于 0")
    private Integer points;

    /** 收货用手机号/备注之类的附加信息，当前只用于兑换备注留痕。 */
    private String remark;
}
