package com.yunshan.user.dto;

import lombok.Data;

import javax.validation.Valid;
import javax.validation.constraints.NotEmpty;
import java.math.BigDecimal;
import java.util.List;

/**
 * 提交订单。
 *
 * <p>amount 是前端看到的**原价合计**（明细相加，不含任何优惠），
 * 只用于"金额被篡改"检测：与后端重算结果不一致直接拒绝。
 * 优惠后的实付由后端算，前端传不进来。
 *
 * <p>idempotencyKey 由端上生成（如 uuid），重复提交同一 key 只会产生一笔订单。
 *
 * <p><b>优惠相关字段（W12 新增）</b>：couponId / pointsUsed 都是「申请」，
 * 不是「指令」——后端会重新校验能不能用、能抵多少，前端传的值只作为
 * 「用户想用哪张券、想用多少积分」的意向。
 */
@Data
public class OrderSubmitDTO {

    /** 不传则使用默认地址。 */
    private Long addressBookId;

    @Valid
    @NotEmpty(message = "订单不能为空")
    private List<OrderItemDTO> items;

    private String remark;

    /** 1 模拟微信 2 模拟余额。 */
    private Integer payMethod = 1;

    /** 明细合计（原价）。后端会重算比对。 */
    private BigDecimal amount;

    private String idempotencyKey;

    /** 下单后是否清空购物车。 */
    private Boolean clearCart = Boolean.TRUE;

    // ---------- 优惠（W12） ----------

    /** 想用的优惠券 id；不传表示不用券。 */
    private Long couponId;

    /** 想用的积分数；不传或 0 表示不用积分。 */
    private Integer pointsUsed;

    /** 1 到店自取 2 配送；不传默认 2（配送）。 */
    private Integer pickupType;

    /** 预约取餐时间，如 "12:30"；不带预约传 null。 */
    private String reserveTime;
}
