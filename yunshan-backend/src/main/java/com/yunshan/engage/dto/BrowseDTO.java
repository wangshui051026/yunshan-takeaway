package com.yunshan.engage.dto;

import lombok.Data;

import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import javax.validation.constraints.NotNull;

/**
 * 上报浏览的入参。
 *
 * <p>浏览上报是<b>高频、可丢</b>的埋点类请求：前端进详情页就发一次，
 * 网络抖动丢几条无所谓。所以这里只做最小校验（类型合法、id 不空），
 * 目标是否还存在交给 Service 静默兜住 —— 顾客点开一个刚下架的菜不应该看到报错弹窗。
 *
 * <p>与 {@link FavoriteDTO} 字段完全相同，但仍分开定义：
 * 两者的语义不同（收藏是主动行为、浏览是被动记录），未来浏览可能加停留时长、
 * 来源页等字段，收藏不会跟着变。合并成一个 DTO 会让这种分化变难受。
 */
@Data
public class BrowseDTO {

    /** 1 菜品 2 套餐。 */
    @NotNull(message = "请指定浏览类型")
    @Min(value = 1, message = "浏览类型只能是 1（菜品）或 2（套餐）")
    @Max(value = 2, message = "浏览类型只能是 1（菜品）或 2（套餐）")
    private Integer targetType;

    @NotNull(message = "请指定浏览目标")
    private Long targetId;
}
