package com.yunshan.stock.dto;

import javax.validation.constraints.NotNull;
import javax.validation.constraints.Size;

/**
 * 沽清 / 恢复售卖入参。
 *
 * <p>{@code reason} 不是必填，但沽清时强烈建议填：
 * 这条原因会进沽清记录表，客服被顾客问「为什么点不了红烧肉」时全靠它回答。
 * 恢复时给不给都行，service 会忽略（恢复不需要理由）。
 *
 * <p>{@code 255} 字上限对齐表字段长度，既防超长报 SQL 错，也防有人往里粘贴一整段文本。
 */
public class SoldoutDTO {

    @NotNull(message = "请选择菜品")
    private Long dishId;

    @Size(max = 255, message = "沽清原因最多 255 个字")
    private String reason;

    public Long getDishId() {
        return dishId;
    }

    public void setDishId(Long dishId) {
        this.dishId = dishId;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }
}
