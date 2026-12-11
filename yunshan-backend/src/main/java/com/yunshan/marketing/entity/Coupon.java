package com.yunshan.marketing.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 顾客持有的券 —— 一券一行，核销即离开「未使用」态。
 *
 * <p><b>为什么这里要把券名、门槛、折扣率全冗余一份（快照）</b>：
 * 商家改模板是常态（改名字、调门槛、缩量）。如果券只存 {@code template_id}、
 * 展示时再 JOIN 模板，那么商家今天把「满 50 减 10」改成「满 80 减 5」，
 * 昨天已经领了券的顾客打开「我的券」会看到条件变了——他领的是 50 减 10，不是 80 减 5。
 * 券上的条件在领取那一刻凝固，这是顾客侧的信任基础。
 *
 * <p><b>没有 deleted 列</b>：券是资产凭证，不能逻辑删除。过期用 {@link #STATUS_EXPIRED} 表达，
 * 顾客的券包里永远看得见「已过期」，这比「券凭空消失」更好解释。
 *
 * <p><b>唯一的并发约束在 {@code coupon_use_record.uk_coupon_use}</b>：
 * 一张券只能核销一次，靠唯一索引兜底，而不是靠「先查 status 再更新」。
 */
@Data
@TableName("coupon")
public class Coupon {

    /** 1 未使用：可用。 */
    public static final int STATUS_UNUSED = 1;
    /** 2 已使用：已被某笔订单核销。 */
    public static final int STATUS_USED = 2;
    /** 3 已过期：到期未用，定时任务或查询时补标。 */
    public static final int STATUS_EXPIRED = 3;

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long templateId;
    private Long userId;
    private String name;
    private Integer type;
    private BigDecimal threshold;
    private BigDecimal discount;
    private BigDecimal discountRate;
    private BigDecimal maxDiscount;
    private Integer scope;
    private String scopeIds;
    private Integer status;
    private LocalDateTime expireTime;
    private LocalDateTime useTime;
    private Long orderId;
    private LocalDateTime createTime;
}
