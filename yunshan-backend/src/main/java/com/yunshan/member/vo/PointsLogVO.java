package com.yunshan.member.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 积分流水展示。
 *
 * <p>为什么不直接返回 {@code UserPointsLog} 实体：实体里有 {@code userId}
 * 这类内部标识，顾客端不需要看到；而且 {@code type} 是数字，
 * 前端每处都要写一遍 switch 才能显示「下单获得」。VO 把这两件事都收口了。
 */
@Data
public class PointsLogVO {

    private Long id;

    /** 变动值：正为获得，负为消耗（前端据此决定绿色/红色）。 */
    private Integer changeAmount;

    /** 变动后余额。 */
    private Integer balanceAfter;

    /** 类型数字（1 得 2 耗 3 退 4 调）。 */
    private Integer type;

    /** 类型中文名。 */
    private String typeText;

    /** 关联订单 id（可空）。 */
    private Long orderId;

    private String remark;

    private LocalDateTime createTime;
}
