package com.yunshan.marketing.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yunshan.marketing.entity.Coupon;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;
import java.util.Map;

/**
 * 顾客券的读写。
 *
 * <p>三个状态迁移（核销 / 回退 / 过期）全部写成 {@code WHERE id=? AND status=期望态} 的
 * 条件更新，返回 1 才算成功。这是项目铁律「状态只走 CAS」在券域的直接落地：
 * 券是钱，一次误改就是一次损失。
 */
@Mapper
public interface CouponMapper extends BaseMapper<Coupon> {

    /**
     * 用户当前「真正可用」的券张数：未使用 + 未过期。
     *
     * <p>过期判断放在 SQL 里而不是 Java 里，避免「库里还有一堆 status=1 但已经过期的券」
     * 被算进可用数量，让顾客看到一个点开全是红字「已过期」的数字。
     */
    @Select("SELECT COUNT(*) FROM coupon WHERE user_id = #{userId} "
            + "AND status = 1 AND expire_time > NOW()")
    int countAvailable(@Param("userId") Long userId);

    /** 用户已领的某模板券张数（普通读，用于领券前给出友好提示）。 */
    @Select("SELECT COUNT(*) FROM coupon WHERE template_id = #{templateId} AND user_id = #{userId}")
    int countUserCoupons(@Param("templateId") Long templateId, @Param("userId") Long userId);

    /**
     * 限领校验用的<b>加锁读</b>。
     *
     * <p>为什么普通 {@code COUNT(*)} 不够：可重复读隔离级别下，普通查询读的是事务开始时的快照，
     * 看不到并发事务刚插入的行，两个线程会各自认为「我只领了 0 张」。
     * {@code FOR UPDATE} 是当前读，能看到已提交的最新数据，并且会把
     * {@code idx_coupon_tpl_user(template_id, user_id)} 这个区间锁住，
     * 让同一模板同一用户的并发领取在此排队。
     *
     * <p>配合 {@link CouponTemplateMapper#casIssue} 在模板行上的排他锁，
     * 同一模板的领取被彻底串行化，「超发」和「超领」两个口子同时堵住。
     */
    @Select("SELECT COUNT(*) FROM coupon WHERE template_id = #{templateId} AND user_id = #{userId} FOR UPDATE")
    int countUserCouponsForUpdate(@Param("templateId") Long templateId, @Param("userId") Long userId);

    /** 用户可用券明细：未使用且未过期，快到期的排前面（顾客优先花掉快过期的）。 */
    @Select("SELECT * FROM coupon WHERE user_id = #{userId} AND status = 1 AND expire_time > NOW() "
            + "ORDER BY expire_time ASC, id ASC")
    List<Coupon> selectUsable(@Param("userId") Long userId);

    /**
     * 核销：1 未使用 → 2 已使用，同时把订单号绑上。
     *
     * <p>{@code expire_time > NOW()} 是必需的：定时任务每天 3 点才扫一次，
     * 顾客完全可能在「刚过期但还没被标记」的窗口里点支付。
     * 用券时补这一刀，比指望定时任务准时更可靠。
     *
     * <p>{@code user_id} 也在条件里：防止越权用别人的券。
     */
    @Update("UPDATE coupon SET status = 2, use_time = NOW(), order_id = #{orderId} "
            + "WHERE id = #{couponId} AND user_id = #{userId} AND status = 1 AND expire_time > NOW()")
    int casLock(@Param("couponId") Long couponId, @Param("userId") Long userId,
                @Param("orderId") Long orderId);

    /**
     * 退款回退：2 已使用 → 1 未使用，并解除订单绑定。
     *
     * <p>{@code order_id = #{orderId}} 不可省：一张券理论上只绑一单，条件里带上订单号，
     * 是为了防止「A 单退款把 B 单用掉的券退回来」这种串单事故。
     */
    @Update("UPDATE coupon SET status = 1, order_id = NULL, use_time = NULL "
            + "WHERE id = #{couponId} AND order_id = #{orderId} AND status = 2")
    int casRevert(@Param("couponId") Long couponId, @Param("orderId") Long orderId);

    /** 全量扫过期（定时任务用）：未使用但已过期 → 已过期。 */
    @Update("UPDATE coupon SET status = 3 WHERE status = 1 AND expire_time < NOW()")
    int expireOverdue();

    /** 单个用户维度的补扫：顾客打开「我的券」时就地修正，不等凌晨 3 点那一跑。 */
    @Update("UPDATE coupon SET status = 3 WHERE user_id = #{userId} AND status = 1 AND expire_time < NOW()")
    int expireOverdueOfUser(@Param("userId") Long userId);

    /** 券量汇总，供券统计使用。 */
    @Select("SELECT COUNT(*) AS receivedCount, "
            + "IFNULL(SUM(CASE WHEN status = 2 THEN 1 ELSE 0 END), 0) AS usedCount, "
            + "IFNULL(SUM(CASE WHEN status = 3 THEN 1 ELSE 0 END), 0) AS expiredCount, "
            + "IFNULL(SUM(CASE WHEN status = 1 THEN 1 ELSE 0 END), 0) AS unusedCount "
            + "FROM coupon")
    Map<String, Object> couponAgg();
}
