package com.yunshan.marketing.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 券核销流水 —— 「哪张券、在哪一单、抵了多少」的唯一留痕。
 *
 * <p><b>为什么核销要有一张独立的流水表，而不是只在 coupon 上改 status</b>：
 * <ol>
 *   <li>对账需要：日结要算「今天券让了多少钱」，只能从流水里 SUM；</li>
 *   <li>退款需要：订单退款时靠 {@code order_id} 找回那张券，把状态改回未使用；</li>
 *   <li>防重复核销：表上 {@code uk_coupon_use(coupon_id)} 唯一索引是最后一道闸门，
 *       比应用层「先查 status 再更新」可靠——后者在并发下有窗口。</li>
 * </ol>
 *
 * <p><b>退款不删流水，只把 {@link #REVERTED} 置 1</b>：这张券确实用过，
 * 只是作废了。删掉的话「券去哪了」就再也查不出来，客诉时无法自证。
 *
 * <p>{@code discountAmount} 记的是<b>实际抵扣金额</b>，不是券面额：
 * 折扣券按订单金额算出来的数往往小于封顶，流水里必须留真实值，
 * 否则「券让了多少钱」会虚高。
 */
@Data
@TableName("coupon_use_record")
public class CouponUseRecord {

    /** 0 未回退：这一单的券还处于「已核销」状态。 */
    public static final int NOT_REVERTED = 0;
    /** 1 已回退：订单退款，券已退回顾客券包，但流水保留。 */
    public static final int REVERTED = 1;

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long couponId;
    private Long orderId;
    private Long userId;
    private BigDecimal discountAmount;
    private Integer reverted;
    private LocalDateTime createTime;
}
