package com.yunshan.marketing.dto;

import lombok.Data;

import javax.validation.constraints.DecimalMax;
import javax.validation.constraints.DecimalMin;
import javax.validation.constraints.Digits;
import javax.validation.constraints.Min;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;
import javax.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 券模板新增/编辑入参。
 *
 * <p><b>为什么这里的校验注解只做「形状校验」，业务规则全放在 Service</b>：
 * 三类券的字段依赖是交叉的——满减要 discount、折扣要 rate + 封顶、无门槛要 threshold=0。
 * 用注解硬表达「type=2 时 maxDiscount 必填」要么写自定义约束、要么堆一堆 {@code @NotNull(groups=...)}，
 * 报错信息还会变成「字段 X 不能为空」这种顾客看不懂的话。
 * 让 Service 里那段 {@code validate} 统一给出「折扣券必须设封顶，否则大额单一次让太多」这种可读提示。
 *
 * <p>注解在这里仍有价值：把明显的空值和离谱数值挡在网关层，
 * 避免 {@code null} 一路传到 {@code BigDecimal.multiply()} 变成 NPE。
 */
@Data
public class CouponTemplateDTO {

    @NotBlank(message = "券名称不能为空")
    @Size(max = 64, message = "券名称最多 64 个字")
    private String name;

    /** 1 满减 2 折扣 3 无门槛；不传默认满减。 */
    @NotNull(message = "请选择券类型（1 满减 / 2 折扣 / 3 无门槛）")
    private Integer type;

    /** 满减门槛；无门槛券填 0。 */
    @DecimalMin(value = "0.00", message = "使用门槛不能为负数")
    @Digits(integer = 8, fraction = 2, message = "门槛金额最多两位小数")
    private BigDecimal threshold;

    /** 满减金额。 */
    @DecimalMin(value = "0.00", message = "抵扣金额不能为负数")
    @Digits(integer = 8, fraction = 2, message = "抵扣金额最多两位小数")
    private BigDecimal discount;

    /**
     * 折扣率，0.85 表示 85 折。
     *
     * <p>上限用 {@code 0.99} 而不是 1：打 100% 折等于白送，那不是券，是 bug。
     * 下限用 {@code 0.01} 挡住 0 和负数。
     */
    @DecimalMin(value = "0.01", message = "折扣率必须在 0 和 1 之间")
    @DecimalMax(value = "0.99", message = "折扣率必须在 0 和 1 之间，且不能是 1（等于不打折）")
    private BigDecimal discountRate;

    /** 折扣券封顶金额，折扣券必填。 */
    @DecimalMin(value = "0.01", message = "折扣券封顶金额必须大于 0")
    @Digits(integer = 8, fraction = 2, message = "封顶金额最多两位小数")
    private BigDecimal maxDiscount;

    /** 发行总量；0 表示不限量。 */
    @Min(value = 0, message = "发行总量不能为负数，0 表示不限量")
    private Integer totalCount;

    /** 每人限领张数，至少 1。 */
    @Min(value = 1, message = "每人限领至少 1 张")
    private Integer perUserLimit;

    /** 领取后有效天数，至少 1 天。 */
    @Min(value = 1, message = "有效期至少 1 天")
    private Integer validDays;

    /** 可领取开始时间；不传表示立即开始。 */
    private LocalDateTime startTime;

    /** 可领取结束时间；不传表示长期有效。 */
    private LocalDateTime endTime;

    /** 1 启用 0 停用；不传默认启用。 */
    private Integer status;

    /** 1 全店 2 指定分类 3 指定菜品。 */
    @NotNull(message = "请选择适用范围（1 全店 / 2 指定分类 / 3 指定菜品）")
    private Integer scope;

    /** 范围 id 列表，逗号分隔；scope≠1 时必填。 */
    @Size(max = 500, message = "范围 id 列表过长")
    private String scopeIds;

    @Size(max = 255, message = "使用说明最多 255 个字")
    private String description;
}
