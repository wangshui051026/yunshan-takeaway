package com.yunshan.marketing.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 优惠券模板 —— 券的「母版」，商家发券、顾客领券都围绕它。
 *
 * <p><b>为什么模板和券要分两张表</b>：模板是「卖什么」，券是「谁手上有一张」。
 * 合成一张表的话，「限量 100 张」这个数字就得跟着每一张券冗余 100 遍，
 * 一旦商家改量，已经发出去的券会被一起改掉——顾客手里那张券的条件应该是领取那一刻定下的。
 *
 * <p><b>三类券的字段占用是互斥的</b>（校验在 {@code CouponTemplateService}）：
 * <ul>
 *   <li>{@link #TYPE_THRESHOLD} 满减：用 {@code threshold} + {@code discount}；</li>
 *   <li>{@link #TYPE_RATE} 折扣：用 {@code discountRate} + {@code maxDiscount}（封顶必填，
 *       否则 2000 元的单打 8.5 折会让商家一次让出 300 元，这不是「促销」，是事故）；</li>
 *   <li>{@link #TYPE_NO_THRESHOLD} 无门槛：{@code threshold = 0}，只用 {@code discount}。</li>
 * </ul>
 *
 * <p><b>发行量 {@code totalCount = 0} 表示不限量</b>，这是刻意的约定：
 * 用 NULL 表示不限量会让索引列多一种「空」语义，0 在 SQL 里做
 * {@code total_count = 0 OR issued_count < total_count} 的条件最直白。
 *
 * <p>常量放在实体上而不是另建常量类：这个域只有三组枚举值，单独开一个文件
 * 会让「改类型」这件事变成两个文件的改动。
 */
@Data
@TableName("coupon_template")
public class CouponTemplate {

    /** 满减券：满 threshold 减 discount。 */
    public static final int TYPE_THRESHOLD = 1;
    /** 折扣券：按 discountRate 打折，最多减 maxDiscount。 */
    public static final int TYPE_RATE = 2;
    /** 无门槛券：threshold 必须为 0。 */
    public static final int TYPE_NO_THRESHOLD = 3;

    /** 1 启用：顾客可以在领券中心领到。 */
    public static final int STATUS_ENABLED = 1;
    /** 0 停用：已发出去的券照常能用，只是不再发新的。 */
    public static final int STATUS_DISABLED = 0;

    /** 1 全店通用。 */
    public static final int SCOPE_ALL = 1;
    /** 2 限指定分类，id 落在 {@link #scopeIds}。 */
    public static final int SCOPE_CATEGORY = 2;
    /** 3 限指定菜品，id 落在 {@link #scopeIds}。 */
    public static final int SCOPE_DISH = 3;

    /** 不限量的约定值：发行总量填 0。 */
    public static final int UNLIMITED = 0;

    @TableId(type = IdType.AUTO)
    private Long id;
    private String name;
    private Integer type;
    private BigDecimal threshold;
    private BigDecimal discount;
    private BigDecimal discountRate;
    private BigDecimal maxDiscount;
    private Integer totalCount;
    private Integer issuedCount;
    private Integer perUserLimit;
    private Integer validDays;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private Integer status;
    private Integer scope;
    private String scopeIds;
    private String description;

    @TableLogic
    private Integer deleted;

    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    private Long createUser;
    private Long updateUser;
}
