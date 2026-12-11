package com.yunshan.delivery.dto;

import lombok.Data;

import javax.validation.constraints.NotNull;

/**
 * 手动派单入参：商家指定「这一单给某个骑手」。
 *
 * <p>为什么手动派单需要 DTO 而不是两个 {@code @RequestParam}：
 * 派单是个带语义的动作（谁，给谁），参数散在 query string 里
 * 会让日志和审计看不出「这是一次派单」。放请求体里，
 * {@code ShopAuditAspect} 记录请求体时能完整留下派给了谁。
 *
 * <p>两个字段都 {@code @NotNull}：派单缺任何一个都无从执行，
 * 与其在 Service 里 if-null，不如让框架在入口就挡掉并给出中文提示。
 */
@Data
public class AssignDTO {

    @NotNull(message = "请选择要派单的订单")
    private Long orderId;

    @NotNull(message = "请选择骑手")
    private Long riderId;
}
