package com.yunshan.delivery.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yunshan.delivery.entity.Rider;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * 骑手 Mapper。
 *
 * <p><b>本接口的核心纪律：在手单数（current_orders）只能靠三个原子 UPDATE 增减，
 * 不许先 select 再 set 再 update。</b>
 *
 * <p>理由是可复现的并发缺陷。假设两个请求同时给骑手 A 派单，写法是：
 * <pre>
 *   Rider r = selectById(1);        // 两个线程都读到 current_orders = 3
 *   r.setCurrentOrders(3 + 1);
 *   updateById(r);                  // 两次都写 4
 * </pre>
 * 结果：实际派出去 2 单，计数只加了 1。之后的派单会一直以为他很闲，
 * 于是继续往他身上压单，直到他手上真的堆了 8 单才停下 —— 而按规则他最多 5 单。
 *
 * <p>{@code UPDATE rider SET current_orders = current_orders + 1} 把「读改写」
 * 交给 InnoDB 的行锁完成，天然原子。返回值是受影响行数：1 表示抢到，
 * 0 表示条件不满足（他下线了 / 已经满了 / 单数已减到 0），调用方必须按失败处理。
 */
@Mapper
public interface RiderMapper extends BaseMapper<Rider> {

    /**
     * 在手单数 +1。
     *
     * <p>{@code status != 3} 是必需的守卫：离线的人不该被加单。
     * 这里<b>没有</b>再加 {@code current_orders < 5} 判断 —— 上限由调用方在挑选
     * 候选骑手时保证（{@link #selectAvailable}），两处都判断会让「第 5 单能不能派」
     * 这种边界问题出现两种答案。真正需要硬兜底时见 {@link #increaseLoadIfNotFull}。
     */
    @Update("UPDATE rider SET current_orders = current_orders + 1, update_time = NOW() "
            + "WHERE id = #{id} AND status != 3")
    int increaseLoad(@Param("id") Long id);

    /**
     * 在手单数 +1，且带「不许超上限」的硬守卫。
     *
     * <p>自动派单用它：候选是按 {@link #selectAvailable} 挑出来的，但挑完到更新之间
     * 有窗口 —— 别人可能刚好把他填满。这条语句把「不超 5 单」变成数据库层面的条件，
     * 窗口直接消失，返回 0 时换下一个骑手即可。
     */
    @Update("UPDATE rider SET current_orders = current_orders + 1, update_time = NOW() "
            + "WHERE id = #{id} AND status != 3 AND current_orders < #{maxLoad}")
    int increaseLoadIfNotFull(@Param("id") Long id, @Param("maxLoad") int maxLoad);

    /**
     * 在手单数 -1。
     *
     * <p>{@code current_orders > 0} 是防负数护栏：送达接口被重复调用时
     * （顾客点了两次、前端重试），第二次这里返回 0，调用方据此判定「这单已经送过了」，
     * 而不是把骑手记成 −1 单 —— 负数会让后续所有排序与判满逻辑全部失真。
     */
    @Update("UPDATE rider SET current_orders = current_orders - 1, update_time = NOW() "
            + "WHERE id = #{id} AND current_orders > 0")
    int decreaseLoad(@Param("id") Long id);

    /** 累计完成单数 +1。只增不减，与在手数各自独立统计。 */
    @Update("UPDATE rider SET total_orders = total_orders + 1, update_time = NOW() WHERE id = #{id}")
    int increaseTotal(@Param("id") Long id);

    /**
     * 设置状态（上线 / 配送中）。
     *
     * <p>{@code deleted = 0} 是显式条件：{@code @Update} 注解走的是裸 SQL，
     * MyBatis-Plus 的逻辑删除不会自动追加。漏掉它就能把已删除的骑手改回在线。
     */
    @Update("UPDATE rider SET status = #{status}, update_time = NOW() WHERE id = #{id} AND deleted = 0")
    int updateStatus(@Param("id") Long id, @Param("status") int status);

    /**
     * 下线：{@code current_orders = 0} 是硬守卫。
     *
     * <p><b>为什么在 SQL 里挡而不是先查再判断</b>：查完到改之间可能刚好被派了一单，
     * 结果就是他带着 2 单下班了 —— 那两单没人送，而且系统认为「骑手在线时领的」，
     * 催单逻辑也找不到人。把条件放进 WHERE，这条 UPDATE 要么成功要么根本没发生过。
     *
     * @return 1 下线成功；0 表示手上还有单（或骑手不存在/已删除）
     */
    @Update("UPDATE rider SET status = 3, update_time = NOW() "
            + "WHERE id = #{id} AND deleted = 0 AND current_orders = 0")
    int goOffline(@Param("id") Long id);

    /**
     * 可接单骑手：在线（status != 3）且在手单数未满上限，按在手单数升序。
     *
     * <p><b>为什么「升序」就是自动派单的全部算法</b>：派单要的是「谁最闲」，
     * 在手单数就是最闲的度量。排序放在 SQL 里而不是 Java 里，是因为这是唯一的
     * 决策依据，放在一处才不会出现「SQL 按单数排、Java 又按别的东西重排」的双口径。
     *
     * <p>次序兜底用 {@code id ASC}：单数相同的骑手按先入职先派，
     * 保证每次调用结果 deterministic（否则同单数时 InnoDB 返回顺序不固定，
     * 测试断言「派给了谁」会随机失败）。
     *
     * <p>注意 status 只排除了 3（离线），没有限定 1：刚接单的骑手 status 会变成 2，
     * 但他只要没满 5 单就还能继续接 —— 高峰期满负荷运转靠的就是这一点。
     */
    @Select("SELECT * FROM rider WHERE deleted = 0 AND status != 3 AND current_orders < #{maxLoad} "
            + "ORDER BY current_orders ASC, id ASC")
    List<Rider> selectAvailable(@Param("maxLoad") int maxLoad);

    /**
     * 按手机号查（含已删除），用于注册查重。
     *
     * <p>为什么不直接用 {@code LambdaQueryWrapper} 的 selectCount：
     * 唯一索引 {@code uk_rider_phone} 是加在物理行上的，逻辑删除的行也占用手机号。
     * 用 MyBatis-Plus 的默认查询会自动带上 {@code deleted = 0}，
     * 于是「删掉骑手 A 再用他的手机号建骑手 B」会在插入时撞唯一索引 ——
     * 提示却是「手机号重复」，而列表里根本看不到那个同名骑手，非常难查。
     * 这里显式查全量，就是为了让提示能说清「这个号被已删除的骑手占着」。
     */
    @Select("SELECT * FROM rider WHERE phone = #{phone} LIMIT 1")
    Rider selectByPhoneIncludeDeleted(@Param("phone") String phone);

    /** 某骑手进行中的配送任务数（用于校验计数是否漂移，也是删除前的安全检查）。 */
    @Select("SELECT COUNT(*) FROM delivery_task WHERE rider_id = #{riderId} AND status IN (2, 3)")
    int countActiveTasks(@Param("riderId") Long riderId);

    /** 今日完成单数（按 arrive_time 落在今天算）。 */
    @Select("SELECT COUNT(*) FROM delivery_task WHERE rider_id = #{riderId} AND status = 4 "
            + "AND arrive_time >= CURDATE() AND arrive_time < DATE_ADD(CURDATE(), INTERVAL 1 DAY)")
    int countTodayDone(@Param("riderId") Long riderId);
}
