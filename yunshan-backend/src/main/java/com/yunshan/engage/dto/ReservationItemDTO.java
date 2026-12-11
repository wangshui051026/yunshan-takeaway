package com.yunshan.engage.dto;

import lombok.Data;

import javax.validation.constraints.Min;
import javax.validation.constraints.NotNull;

/**
 * 预约单里的一个明细项：菜品或套餐二选一。
 *
 * <p>只收 id 与数量，<b>不收单价</b>：单价一律由后端从 DB 取，
 * 前端传的价格既不可信也没必要传（传了只会诱发「以后端为准静默修正」的坏习惯）。
 *
 * <p>{@code dishId} 与 {@code setmealId} 互斥，由 Service 校验并给中文提示 ——
 * 两者同时为空或同时有值都说明调用方有 bug，必须报出来而不是猜。
 */
@Data
public class ReservationItemDTO {

    private Long dishId;

    private Long setmealId;

    @NotNull(message = "预约明细缺少数量")
    @Min(value = 1, message = "预约数量至少为 1")
    private Integer number;
}
