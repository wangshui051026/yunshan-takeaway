package com.yunshan.member.dto;

import lombok.Data;

import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;
import javax.validation.constraints.Size;

/**
 * 后台手动调整积分（加分补偿 / 扣分处罚）。
 *
 * <p><b>为什么用 delta 而不是「目标余额」</b>：调整是「加 50 分补偿」这种相对动作，
 * 用绝对值会把并发下的写入变成覆盖 —— 运营填 100 时不知道用户刚刚又赚了 20，
 * 一保存就把那 20 抹掉了。delta 天然可叠加，重复提交也只是多调一次（且有 reason 可查）。
 *
 * <p><b>为什么必须填 reason</b>：积分能直接换钱（100 分 = 1 元），
 * 没有理由的调整等于一笔没有凭证的账。客服事后被问「为什么我的分少了」，
 * 只有 reason 能回答。
 *
 * <p>范围限制在 ±100000：一次调十万分已经远超正常补偿的量级，
 * 真需要这么大额度应该走运营审批而不是单点一个按钮。
 */
@Data
public class PointsAdjustDTO {

    @NotNull(message = "顾客 id 不能为空")
    private Long userId;

    /** 调整值：正为加、负为减；不允许 0（提交了 0 说明填错了）。 */
    @NotNull(message = "调整值不能为空")
    @Min(value = -100000, message = "单次最多扣减 100000 分")
    @Max(value = 100000, message = "单次最多增加 100000 分")
    private Integer delta;

    @NotBlank(message = "调整原因不能为空")
    @Size(max = 200, message = "原因最多 200 字")
    private String reason;
}
