package com.yunshan.finance.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yunshan.finance.entity.DailyReconciliation;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDate;

/**
 * 日对账表的读写。
 *
 * <p>这里有三个「开关」型 SQL（重算 / 封账 / 解封），共同点是**都把 {@code locked}
 * 放进 WHERE 条件**：让数据库来判断「能不能改」，而不是应用层先 select 看一眼再决定。
 * 应用层的两步写在两个人同时点的情况下挡不住——这和订单状态只走 CAS 是同一个道理。
 */
@Mapper
public interface DailyReconciliationMapper extends BaseMapper<DailyReconciliation> {

    /** 按业务日期取一行。uk_recon_date 唯一，最多一条。 */
    @Select("SELECT * FROM daily_reconciliation WHERE biz_date = #{bizDate}")
    DailyReconciliation selectByBizDate(@Param("bizDate") LocalDate bizDate);

    /**
     * 重算已有的一天：<b>只有未封账的行会被更新</b>。
     *
     * <p>返回 0 有两种含义，调用方必须分开处理：
     * <ul>
     *   <li>这一天的行不存在 → 首次生成，走 insert；</li>
     *   <li>行存在但 {@code locked = 1} → 已封账，必须拒绝并给出明确提示。</li>
     * </ul>
     * 只回一个 0 而不区分，就会把「已封账」误报成「生成失败」，用户不知道该找谁。
     *
     * <p>注意这里<b>不更新 biz_date</b>（它是 WHERE 条件），也不更新 locked / create_time。
     */
    @Update("UPDATE daily_reconciliation SET "
            + "order_count = #{r.orderCount}, paid_count = #{r.paidCount}, refund_count = #{r.refundCount}, "
            + "gross_amount = #{r.grossAmount}, refund_amount = #{r.refundAmount}, net_amount = #{r.netAmount}, "
            + "coupon_amount = #{r.couponAmount}, avg_ticket = #{r.avgTicket}, update_time = NOW() "
            + "WHERE biz_date = #{r.bizDate} AND locked = 0")
    int updateUnlocked(@Param("r") DailyReconciliation record);

    /** 封账：0 → 1。返回 0 表示为未生成或已经封过。 */
    @Update("UPDATE daily_reconciliation SET locked = 1, update_time = NOW() "
            + "WHERE biz_date = #{bizDate} AND locked = 0")
    int lockByBizDate(@Param("bizDate") LocalDate bizDate);

    /** 解封：1 → 0。返回 0 表示为未生成或本来就没封。 */
    @Update("UPDATE daily_reconciliation SET locked = 0, update_time = NOW() "
            + "WHERE biz_date = #{bizDate} AND locked = 1")
    int unlockByBizDate(@Param("bizDate") LocalDate bizDate);
}
