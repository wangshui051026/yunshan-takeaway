package com.yunshan.member.vo;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 可兑换项：用固定积分换固定面额的优惠券。
 *
 * <p><b>为什么不建独立的兑换商品表</b>：当前需求只有「积分换券」这一种形态，
 * 独立建表要配后台 CRUD、上下架、库存，一期用不上。这里用一份可配置的常量清单
 * （见 {@code PointsRedeemService}），要加档位改一行数组即可；
 * 真要做成商品化再迁表，届时前端接口形状不用变。
 *
 * <p>{@code pointsCost} 与 {@code couponAmount} 都是「整数分/整数元」，
 * 刻意不引入小数：兑换比例一目了然（100 积分 = 1 元），用户能自己口算出划算不划算。
 */
@Data
public class PointsRedeemOptionVO {

    /** 可兑换项 id（1 起步，与清单顺序一致）。 */
    private Long id;

    /** 展示名，如「5 元无门槛券」。 */
    private String name;

    /** 需要的积分。 */
    private Integer pointsCost;

    /** 券面额（元）。 */
    private BigDecimal couponAmount;

    /** 券的使用门槛（元）；0 表示无门槛。 */
    private BigDecimal threshold;

    /** 权益说明。 */
    private String description;

    /** 当前用户能不能兑（余额够不够）。 */
    private Boolean affordable;
}
