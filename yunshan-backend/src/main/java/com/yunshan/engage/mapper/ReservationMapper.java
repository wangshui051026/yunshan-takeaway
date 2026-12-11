package com.yunshan.engage.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yunshan.engage.entity.Reservation;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDate;
import java.util.List;

/**
 * 预约单读写。
 *
 * <p>所有状态流转一律条件更新（CAS）：{@code WHERE id=? AND status=期望态}，
 * 返回 1 才是抢到了这次流转。理由与订单一致 —— 先查后改在并发下会丢更新。
 */
@Mapper
public interface ReservationMapper extends BaseMapper<Reservation> {

    /** 1 待确认 → 2 已确认（商家确认）。 */
    @Update("UPDATE reservation SET status = 2, update_time = NOW() WHERE id = #{id} AND status = 1")
    int confirm(@Param("id") Long id);

    /** 2 已确认 → 3 已完成（顾客取餐）。 */
    @Update("UPDATE reservation SET status = 3, update_time = NOW() WHERE id = #{id} AND status = 2")
    int complete(@Param("id") Long id);

    /**
     * 取消：只能从 1 待确认 / 2 已确认 出发，且必须限定 user_id。
     *
     * <p>把 {@code user_id = #{userId}} 写进 WHERE 而不是先 select 再比对：
     * 越权判断和状态判断在同一个原子操作里完成，不存在「查的时候是自己的、
     * 改的时候已经被转走」这种窗口。
     */
    @Update("UPDATE reservation SET status = 4, update_time = NOW() "
            + "WHERE id = #{id} AND user_id = #{userId} AND status IN (1, 2)")
    int cancel(@Param("id") Long id, @Param("userId") Long userId);

    /**
     * 统计某天某时段的<b>有效</b>预约数（占位量）。
     *
     * <p>什么算「占用时段」：1 待确认、2 已确认、3 已完成都算 ——
     * 已经取完餐的单确实占过这个时段的名额；只有 4 已取消要排除。
     * 如果把已完成也排除掉，商家下午看历史时段会显示「全部可约」，
     * 与实际接待量对不上。
     */
    @Select("SELECT COUNT(*) FROM reservation "
            + "WHERE reserve_date = #{date} AND reserve_time = #{time} AND status IN (1, 2, 3)")
    int countOccupied(@Param("date") LocalDate date, @Param("time") String time);

    /**
     * 加锁统计某天某时段的占用量（当前读，绕过 RR 快照）。
     *
     * <p>为什么需要它：创建预约时先 {@code countOccupied} 判满、再 insert，
     * 这两步之间在可重复读（默认隔离级别）下<b>看不到别人刚提交的行</b> ——
     * 它是同一个快照。20 个顾客同时抢最后一个名额，20 个都看到「还有 1 个」，
     * 全都插进去，厨房就接到 40 单。
     *
     * <p>{@code FOR UPDATE} 是锁定读：会读到最新提交的版本并锁住扫到的行，
     * 于是并发请求在这里串行化。插完再查一次，超了整单回滚，保证不超卖。
     */
    @Select("SELECT COUNT(*) FROM reservation "
            + "WHERE reserve_date = #{date} AND reserve_time = #{time} AND status IN (1, 2, 3) FOR UPDATE")
    int countOccupiedForUpdate(@Param("date") LocalDate date, @Param("time") String time);

    /**
     * 某天各时段已占用的单数，一次查完供 timeSlots 用。
     *
     * <p>为什么一次查而不是循环 count：8 个时段 8 次查询，每一轮都是往返开销；
     * 而这张表按 (reserve_date, status) 有索引，一次分组比 8 次点查快得多。
     */
    @Select("SELECT reserve_time AS reserveTime, COUNT(*) AS occupied FROM reservation "
            + "WHERE reserve_date = #{date} AND status IN (1, 2, 3) "
            + "GROUP BY reserve_time")
    List<java.util.Map<String, Object>> countOccupiedGroupByTime(@Param("date") LocalDate date);
}
