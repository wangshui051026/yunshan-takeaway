package com.yunshan.delivery.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yunshan.delivery.entity.DeliveryTask;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * 配送任务 Mapper。
 *
 * <p><b>本接口的核心纪律：状态迁移一律 CAS（条件更新），返回值 0 就是失败。</b>
 *
 * <p>最要紧的是 {@link #assign}。它同时承担三个职责，缺一不可：
 * <ol>
 *   <li><b>抢单判定</b>：{@code WHERE order_id = ? AND status = 1} —— 两个管理员同时
 *       点「自动派单」，只有一个能把 status 从 1 改走，另一个影响 0 行，直接放弃。
 *       这就是「一单不会派给两个骑手」的唯一保证，不能靠先查后改。</li>
 *   <li><b>写入骑手与派单时间</b>：rider_id 与 assign_time 在同一条 UPDATE 里落地，
 *       避免「派了单但没写时间」导致平均时长统计缺行。</li>
 *   <li><b>把任务状态推进到 2</b>：与订单状态 3（已接单）对齐。</li>
 * </ol>
 *
 * <p>为什么用 {@code order_id} 而不是 {@code id} 做条件：对外一律用订单号定位，
 * 调用方手上只有 orderId；{@code uk_delivery_order} 保证这条件是唯一的。
 */
@Mapper
public interface DeliveryTaskMapper extends BaseMapper<DeliveryTask> {

    /**
     * 派单：待派(1) → 已派(2)，同时写骑手与派单时间。
     *
     * @return 1 抢到；0 表示这单已经被别人派走或已取消
     */
    @Update("UPDATE delivery_task SET rider_id = #{riderId}, status = 2, assign_time = NOW(), "
            + "update_time = NOW() WHERE order_id = #{orderId} AND status = 1")
    int assign(@Param("orderId") Long orderId, @Param("riderId") Long riderId);

    /** 取货：已派(2) → 已取货(3)。 */
    @Update("UPDATE delivery_task SET status = 3, pickup_time = NOW(), update_time = NOW() "
            + "WHERE order_id = #{orderId} AND status = 2")
    int pickup(@Param("orderId") Long orderId);

    /**
     * 送达：已取货(3) → 已送达(4)。
     *
     * <p>条件写死 {@code status = 3}，不从 2 也能跳过来 ——
     * 「没取货就送达」在现实里不可能，在系统里必须被拒。
     * 重复送达时这里返回 0，Service 据此抛出「这单已经送达过了」，
     * 而不会重复给骑手加完成数（那是真实的工资/绩效，不能重复计）。
     */
    @Update("UPDATE delivery_task SET status = 4, arrive_time = NOW(), update_time = NOW() "
            + "WHERE order_id = #{orderId} AND status = 3")
    int arrive(@Param("orderId") Long orderId);

    /**
     * 取消：待派(1) 或 已派(2) → 已取消(5)。
     *
     * <p>不允许取消 3（已取货）：餐已经在骑手手上，此时取消等于餐丢了，
     * 该走的是退款或异常上报流程，不是「取消配送」。
     * 已送达(4) 与已取消(5) 都是终态，条件里自然排除。
     */
    @Update("UPDATE delivery_task SET status = 5, update_time = NOW() "
            + "WHERE order_id = #{orderId} AND status IN (1, 2)")
    int cancel(@Param("orderId") Long orderId);

    /** 按订单查配送任务（一单一个，唯一）。 */
    @Select("SELECT * FROM delivery_task WHERE order_id = #{orderId}")
    DeliveryTask selectByOrderId(@Param("orderId") Long orderId);

    /**
     * 待派单列表：status=1，按创建时间正序（等最久的排最前）。
     *
     * <p>排序用 {@code create_time ASC, id ASC}：先按时间，再用 id 兜底。
     * 只用时间会有并列（同一秒下的两单），并列时 InnoDB 顺序不保证，
     * 列表会在刷新之间跳动，商家会以为「漏了一单又冒出来」。
     */
    @Select("SELECT * FROM delivery_task WHERE status = 1 ORDER BY create_time ASC, id ASC LIMIT #{limit}")
    List<DeliveryTask> selectPending(@Param("limit") int limit);

    /**
     * 超时未派单的订单 id：任务还是待派，且建了超过 N 分钟。
     *
     * <p>给定时任务用。条件里带 {@code status = 1}，所以已经派出去的不会被重复处理；
     * 这也意味着「派单失败」的单会在下一轮继续被扫到，直到派出去或超时太久人工介入 ——
     * 这是刻意的：一直派不出去说明运力真的不够，需要有人看见。
     *
     * <p>用 {@code create_time} 而不是订单的 {@code checkout_time}：配送任务是支付后
     * 创建的，两者只差几毫秒，但 create_time 是本地表自己的字段，不依赖跨表时间比较。
     */
    @Select("SELECT order_id FROM delivery_task WHERE status = 1 "
            + "AND create_time < DATE_SUB(NOW(), INTERVAL #{minutes} MINUTE) "
            + "ORDER BY id ASC LIMIT #{limit}")
    List<Long> selectTimeoutPendingOrderIds(@Param("minutes") int minutes, @Param("limit") int limit);

    /**
     * 平均配送时长（分钟）：所有已送达任务的 (arrive_time − assign_time) 平均。
     *
     * <p>用 SQL 聚合而不是拉全表到 Java 里算：数据量会持续增长，
     * 而这是个每次打开总览页都要的数字。{@code TIMESTAMPDIFF(MINUTE, ...)} 直接给出分钟数。
     *
     * <p>{@code assign_time IS NOT NULL} 必须加：理论上已送达的任务一定有派单时间，
     * 但历史数据或人工补录可能缺，缺的行会把 AVG 拉偏（TIMESTAMPDIFF 遇到 NULL 返回 NULL，
     * AVG 会跳过它，看似没事 —— 但若<b>全部</b>都是 NULL，AVG 返回 NULL 而不是 0，
     * 前端拿到 null 会显示成空白而不是「暂无数据」）。
     */
    @Select("SELECT AVG(TIMESTAMPDIFF(MINUTE, assign_time, arrive_time)) FROM delivery_task "
            + "WHERE status = 4 AND assign_time IS NOT NULL AND arrive_time IS NOT NULL")
    BigDecimal avgDeliveryMinutes();

    /** 平均配送距离（km），口径同上：只算已送达且落了距离的。 */
    @Select("SELECT AVG(distance_km) FROM delivery_task WHERE status = 4 AND distance_km IS NOT NULL")
    BigDecimal avgDistanceKm();

    /** 今日完成单数（arrive_time 落在今天）。 */
    @Select("SELECT COUNT(*) FROM delivery_task WHERE status = 4 "
            + "AND arrive_time >= CURDATE() AND arrive_time < DATE_ADD(CURDATE(), INTERVAL 1 DAY)")
    int countTodayDone();

    /** 待派单数量。 */
    @Select("SELECT COUNT(*) FROM delivery_task WHERE status = 1")
    int countPending();

    /** 全部任务（后台只读用），按 id 倒序：新单在前。 */
    @Select("SELECT * FROM delivery_task ORDER BY id DESC LIMIT #{limit}")
    List<DeliveryTask> selectAll(@Param("limit") int limit);

    /**
     * 骑手排行榜：按指定日期区间内的完成单数降序。
     *
     * <p>返回 Map 而不是专门的 VO：这是聚合投影，字段随统计口径变化，
     * 为它单独建一个实体类会让 entity 包混进「不是表」的东西。
     * 键名用别名固定（riderId / doneCount / avgMinutes），Service 按名取值。
     *
     * <p>只统计有送达记录的骑手（INNER JOIN → 用 EXISTS 语义），
     * 一单没送的骑手不该出现在排行榜末尾 —— 排行榜是给人看的激励，
     * 不是骑手花名册。
     */
    @Select("SELECT t.rider_id AS riderId, COUNT(*) AS doneCount, "
            + "AVG(TIMESTAMPDIFF(MINUTE, t.assign_time, t.arrive_time)) AS avgMinutes "
            + "FROM delivery_task t WHERE t.status = 4 AND t.rider_id IS NOT NULL "
            + "AND t.arrive_time >= #{start} AND t.arrive_time < #{end} "
            + "GROUP BY t.rider_id ORDER BY doneCount DESC, avgMinutes ASC, t.rider_id ASC "
            + "LIMIT #{limit}")
    List<Map<String, Object>> selectRank(@Param("start") String start, @Param("end") String end,
                                         @Param("limit") int limit);
}
