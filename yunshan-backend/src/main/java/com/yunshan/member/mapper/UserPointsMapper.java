package com.yunshan.member.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yunshan.member.entity.UserPoints;
import com.yunshan.member.vo.PointsAccountVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;
import java.util.Map;

/**
 * 积分账户读写。<b>余额变动全部是单条原子 UPDATE，没有一处「先查后改」</b>。
 *
 * <p>三条不许破的边界：
 * <ol>
 *   <li>加余额用 {@link #addBalance}：一条语句同时更新 balance 与 total_earned，
 *       并用 {@code balance + delta >= 0} 兜住「不许扣成负数」；</li>
 *   <li>扣余额用 {@link #deductBalance}：{@code WHERE balance >= points} 的 CAS，
 *       返回 0 就是余额不足，调用方必须抛错，不能重试到成功为止；</li>
 *   <li>等级只由 {@link #updateLevel} 改，且带 {@code level <> 新值} 条件 ——
 *       等级没变时不产生一次无意义的行更新。</li>
 * </ol>
 *
 * <p><b>关于 CASE WHEN 下沉到 SQL</b>：本项目的分层纪律是不把业务判断写进 SQL。
 * 这里是一次有意的例外：{@code total_earned} 只增不减这条不变量必须和
 * {@code balance} 的变更在<b>同一条语句</b>里完成，否则两个并发写会各自算出
 * 不同的 total_earned（应用层先读后写必丢更新）。业务判断（谁该升到几级）
 * 仍然在 Service 里，SQL 只负责守住不变量。
 */
@Mapper
public interface UserPointsMapper extends BaseMapper<UserPoints> {

    /**
     * 原子调整余额：正数加、负数扣，扣完不许为负。
     *
     * <p>{@code total_earned} 只在加积分时增长（CASE WHEN delta > 0），
     * 因为它是升级依据：花掉积分不该让人掉级，退款扣回也不该抹掉历史贡献。
     *
     * @return 影响行数：1 表示成功，0 表示账户不存在或余额不足
     */
    @Update("UPDATE user_points SET balance = balance + #{delta}, "
            + "total_earned = total_earned + CASE WHEN #{delta} > 0 THEN #{delta} ELSE 0 END "
            + "WHERE user_id = #{userId} AND balance + #{delta} >= 0")
    int addBalance(@Param("userId") Long userId, @Param("delta") int delta);

    /**
     * 扣余额（CAS）：余额够才扣。
     *
     * <p>用 {@code WHERE balance >= #{points}} 而不是「先 select 余额再判断」：
     * 后者在并发下两个请求都能读到 100，各自扣 80 之后余额变成 -60。
     *
     * @return 1 扣成功；0 余额不足或账户不存在
     */
    @Update("UPDATE user_points SET balance = balance - #{points} "
            + "WHERE user_id = #{userId} AND balance >= #{points}")
    int deductBalance(@Param("userId") Long userId, @Param("points") int points);

    /**
     * 扣余额但最多扣到 0（退款场景专用）。
     *
     * <p>为什么需要它：退款要扣回本单奖励的积分，可用户可能已经花掉一部分。
     * 此时按「有多少扣多少」处理，是这个业务域的通行做法（差的那部分系统兜底），
     * 直接扣成负数会让后续所有积分操作都要处理「余额为负」这个异常态。
     *
     * @return 影响行数（账户存在恒为 1）
     */
    @Update("UPDATE user_points SET balance = balance - LEAST(balance, #{points}) "
            + "WHERE user_id = #{userId}")
    int deductBalanceClamped(@Param("userId") Long userId, @Param("points") int points);

    @Select("SELECT * FROM user_points WHERE user_id = #{userId}")
    UserPoints selectByUserId(@Param("userId") Long userId);

    /**
     * 加行锁读余额：退款流程要先确认「实际能扣回多少」再写。
     *
     * <p>这里允许「读-算-写」是因为读的是 {@code FOR UPDATE} 的当前读，
     * 行锁一直持到事务提交，中间没有别的写能插进来 —— 与「先查后改」的空窗问题不是一回事。
     */
    @Select("SELECT balance FROM user_points WHERE user_id = #{userId} FOR UPDATE")
    Integer lockBalance(@Param("userId") Long userId);

    /** 等级变更（等级没变时不写）。 */
    @Update("UPDATE user_points SET level = #{level} WHERE user_id = #{userId} AND level <> #{level}")
    int updateLevel(@Param("userId") Long userId, @Param("level") int level);

    /** 定时任务用：全量会员 id（只取 id，避免把整表读进内存）。 */
    @Select("SELECT user_id FROM user_points")
    List<Long> selectAllUserIds();

    /**
     * 商家端会员列表：积分账户 join 顾客表。
     *
     * <p>手机号在 Service 层脱敏，SQL 原样返回 —— 脱敏规则只能有一处（MaskUtils），
     * 写进 SQL 就会变成两套。
     */
    @Select("<script>"
            + "SELECT p.user_id AS userId, p.balance, p.total_earned, p.level, "
            + "u.nickname, u.phone "
            + "FROM user_points p LEFT JOIN `user` u ON u.id = p.user_id AND u.deleted = 0 "
            + "WHERE 1 = 1 "
            + "<if test='level != null'>AND p.level = #{level} </if>"
            + "<choose>"
            + "<when test='sort != null and sort.equals(\"level\")'>"
            + "ORDER BY p.level DESC, p.total_earned DESC"
            + "</when>"
            + "<otherwise>ORDER BY p.total_earned DESC, p.balance DESC</otherwise>"
            + "</choose>"
            + " LIMIT #{limit}"
            + "</script>")
    List<PointsAccountVO> selectMemberList(@Param("level") Integer level,
                                           @Param("sort") String sort,
                                           @Param("limit") int limit);

    /** 单个会员（商家端详情用）：同一条 JOIN，只是按 user_id 精确取。 */
    @Select("SELECT p.user_id AS userId, p.balance, p.total_earned, p.level, "
            + "u.nickname, u.phone "
            + "FROM user_points p LEFT JOIN `user` u ON u.id = p.user_id AND u.deleted = 0 "
            + "WHERE p.user_id = #{userId}")
    PointsAccountVO selectMemberByUserId(@Param("userId") Long userId);

    /** 后台统计：各等级人数。{@code level} / {@code memberCount} 两个别名给 Service 直接用。 */
    @Select("SELECT level AS level, COUNT(*) AS memberCount FROM user_points GROUP BY level ORDER BY level")
    List<Map<String, Object>> countGroupByLevel();

    /** 后台统计：会员总数。 */
    @Select("SELECT COUNT(*) FROM user_points")
    long countMembers();

    /** 后台统计：当前积分总存量（所有用户余额之和）。 */
    @Select("SELECT IFNULL(SUM(balance), 0) FROM user_points")
    long sumBalance();

    /**
     * 把本单实得积分回写到订单行（{@code orders.points_earned}）。
     *
     * <p><b>为什么由积分模块来写这个列</b>：这个数字只有发放积分的那一刻才确定
     * （就算得清，也可能因为幂等重放而不发）。订单模块在下单时并不知道，
     * 让它再回头补写会多一次跨模块调用；写在这里，发放与回写在同一个事务里，
     * 订单详情页能直接显示「本单获得 88 积分」。
     *
     * <p>用 {@code COALESCE(points_earned, 0) = 0} 做条件，避免重复回调把已回写的值覆盖成别的数。
     */
    @Update("UPDATE orders SET points_earned = #{points} "
            + "WHERE id = #{orderId} AND COALESCE(points_earned, 0) = 0")
    int fillOrderPointsEarned(@Param("orderId") Long orderId, @Param("points") int points);

    /**
     * 找「已支付但还没发积分」的订单（补发任务用）。
     *
     * <p>为什么用 {@code LEFT JOIN ... IS NULL} 而不是 {@code NOT IN}：
     * 后者在 {@code order_id} 允许为 NULL 的列上会返回空集（三值逻辑），
     * 而「手动调整」那些行的 order_id 正是 NULL，看起来没事、实际会把整批补发挡死。
     *
     * <p>只取最近 {@code days} 天：更早的订单由人工处理，自动补发翻历史账风险更大。
     */
    @Select("SELECT o.id FROM orders o "
            + "LEFT JOIN user_points_log l ON l.order_id = o.id AND l.type = 1 "
            + "WHERE l.id IS NULL AND o.status IN (2, 3, 4, 5) AND o.amount > 0 "
            + "AND o.order_time >= DATE_SUB(NOW(), INTERVAL #{days} DAY) "
            + "ORDER BY o.id LIMIT #{limit}")
    List<Long> selectPaidOrdersWithoutPoints(@Param("days") int days, @Param("limit") int limit);
}
