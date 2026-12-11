package com.yunshan.engage.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 预约单展示视图。
 *
 * <p>刻意多带 {@code statusText}：小程序要在列表上直接显示「待确认 / 已确认」，
 * 前端各写一份状态映射迟早会漏一个分支（订单模块就踩过，7 个状态写错了 2 个）。
 * 文案由后端给，前端只负责上色。
 *
 * <p>明细从 {@code items_json} 反序列化回来，不重新查菜品表 ——
 * 菜品改名后旧预约单必须显示当时看到的名字，否则顾客对不上自己订了什么。
 */
@Data
public class ReservationVO {

    private Long id;

    /** 预约单号（YY + 日期 + 随机），顾客报给前台时用这个。 */
    private String reservationNo;

    private String consignee;
    private String phone;

    private LocalDate reserveDate;

    /** 时段字符串，如 {@code 12:00}。 */
    private String reserveTime;

    /** 1 到店自取 2 配送。 */
    private Integer pickupType;
    private String pickupTypeText;

    /** 预估金额（按快照单价算）。 */
    private BigDecimal amount;

    private Integer status;

    /** 状态中文名，见 Reservation 的 4 态说明。 */
    private String statusText;

    private String remark;

    /** 菜品明细快照。 */
    private List<ReservationItemVO> items;

    private LocalDateTime createTime;

    /** 单个明细项：名字/图片/单价/数量/小计，全部是下单那一刻的快照。 */
    @Data
    public static class ReservationItemVO {
        /** 1 菜品 2 套餐。 */
        private Integer itemType;
        private Long itemId;
        private String name;
        private String image;
        private BigDecimal price;
        private Integer number;
        private BigDecimal amount;
    }
}
