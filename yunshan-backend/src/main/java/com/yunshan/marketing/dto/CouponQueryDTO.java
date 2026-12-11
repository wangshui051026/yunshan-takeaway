package com.yunshan.marketing.dto;

import lombok.Data;

/**
 * 券模板查询条件（商家端列表 / 后台只读列表共用）。
 *
 * <p>三个可空字段对应界面上三个筛选器：状态、名称关键字、类型。
 * 全为空表示「不筛」，不要在这里塞默认值——默认值会把「查全部」变成一个查不到全部的条件。
 *
 * <p><b>分页参数为什么是 page/pageSize 而不是游标</b>：券模板是低频变化的配置表
 * （一个店几十个模板），不是订单那种持续新增的流水，翻页错位的风险几乎为零，
 * 而商家需要一个「第 3 页」的概念去对照界面的页码。订单列表用游标是因为它是流水，
 * 两者的取舍不同，不是风格不一致。
 */
@Data
public class CouponQueryDTO {

    /** 1 启用 0 停用；null 表示不按状态筛。 */
    private Integer status;

    /** 券名称模糊匹配；空串当 null 处理（空串 like 会命中所有行）。 */
    private String name;

    /** 1 满减 2 折扣 3 无门槛；null 表示不按类型筛。 */
    private Integer type;

    /** 页码，从 1 开始。 */
    private Integer page;

    /** 每页条数，服务层会夹到 1–100。 */
    private Integer pageSize;
}
