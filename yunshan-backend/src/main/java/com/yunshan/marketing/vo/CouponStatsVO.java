package com.yunshan.marketing.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/**
 * 券统计（商家端「券效果」页 / 后台监管页共用）。
 *
 * <p><b>核销率为什么由后端算</b>：它是「使用量 / 领取量」，分母为 0 时要给 0 而不是
 * 除零异常，这个边界前端很容易漏。后端算一次，两个端显示同一个数。
 *
 * <p><b>为什么既有汇总又有分行明细</b>：汇总回答「这套券整体效果如何」，
 * 分行回答「哪张券是白发的」。只给汇总的话，商家看到核销率 12% 也不知道该停掉哪一张。
 */
@Data
public class CouponStatsVO {

    // ---------------- 汇总 ----------------

    /** 模板总数（不含已删除）。 */
    private Integer templateCount;

    /** 发行量合计；不限量模板按 0 计（它们的「量」没有上限，加进来没有意义）。 */
    private Integer issueCount;

    /** 不限量模板的个数，用来解释「为什么发行量和实际能发的量对不上」。 */
    private Integer unlimitedTemplateCount;

    /** 领取量：已发放到顾客手里的券张数（= Σ issued_count）。 */
    private Integer receivedCount;

    /** 使用量：已核销的券张数（status=2）。 */
    private Integer usedCount;

    /** 过期量：到期未用的券张数（status=3）。 */
    private Integer expiredCount;

    /** 仍在券包里、还没用的张数（status=1，含已过期但尚未被标记的）。 */
    private Integer unusedCount;

    /** 核销率，百分数 0–100，保留一位小数。 */
    private BigDecimal useRate;

    /** 总抵扣金额：只算未回退的核销流水。 */
    private BigDecimal totalDiscount;

    // ---------------- 明细 ----------------

    /** 按模板分行的效果明细。 */
    private List<TemplateStat> templates;

    /**
     * 单张模板的效果。
     *
     * <p>核销率口径与汇总一致，都是「使用量 / 领取量」而不是「使用量 / 发行量」：
     * 发行量里可能还有一大半没被领走，拿它做分母会把一张很受欢迎的券算成「效果差」。
     */
    @Data
    public static class TemplateStat {
        private Long templateId;
        private String name;
        private Integer issuedCount;
        private Integer usedCount;
        private BigDecimal discountAmount;
        private BigDecimal useRate;
    }
}
