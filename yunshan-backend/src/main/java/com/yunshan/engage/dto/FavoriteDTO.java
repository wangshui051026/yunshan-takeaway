package com.yunshan.engage.dto;

import lombok.Data;

import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import javax.validation.constraints.NotNull;

/**
 * 收藏 / 取消收藏的入参。
 *
 * <p>{@code targetType} 用 {@code @Min}/{@code @Max} 卡死 1..2 而不是在 Service 里 if：
 * 这是纯格式约束（不需要查库），放注解上能让 Controller 层直接挡掉，
 * 错误信息也和项目其他接口一致（GlobalExceptionHandler 统一转 400）。
 *
 * <p>为什么不用枚举：数据库里存的是 TINYINT，其他表（订单状态、消息类型）
 * 都是整型常量 + 中文名映射，这里跟着走，避免一半枚举一半整型。
 */
@Data
public class FavoriteDTO {

    /** 1 菜品 2 套餐。 */
    @NotNull(message = "请指定收藏类型")
    @Min(value = 1, message = "收藏类型只能是 1（菜品）或 2（套餐）")
    @Max(value = 2, message = "收藏类型只能是 1（菜品）或 2（套餐）")
    private Integer targetType;

    @NotNull(message = "请指定收藏目标")
    private Long targetId;
}
