package com.yunshan.stock.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yunshan.stock.entity.DishStock;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDate;
import java.util.List;

/**
 * 日库存读写。三条写 SQL 都是<b>单语句条件更新</b>，靠 InnoDB 行锁 + WHERE 条件保证并发安全。
 *
 * <p>为什么不用「先 select 再 updateById」：
 * 库存是这个系统里唯一「多卖一份就多发一份货」的字段，读-改-写在并发下必然超卖。
 * 两个请求同时读到 {@code soldCount=9}，各自加 1 写回 10 —— 卖了两份，库存只减一份。
 * {@code SET sold_count = sold_count + #{qty} WHERE ... AND <上限条件>} 由 MySQL
 * 在同一语句内完成读-判-写，中间插不进第三个请求。
 *
 * <p>业务规则（该不该沽清、总量能不能调）写在 Service。这里保留的只有
 * 「必须靠数据库原子性才判得准」的条件——上限校验不属于业务下沉，
 * 它是并发安全的<b>必要条件</b>，挪到 Java 里判就失去意义了。
 */
@Mapper
public interface DishStockMapper extends BaseMapper<DishStock> {

    /**
     * 原子加已售。三个条件是超卖防线的全部：
     * <ol>
     *   <li>{@code stock_date} 等值——不同天的库存互不影响；</li>
     *   <li>{@code soldout = 0}——手工沽清的菜一份都不许卖出去；</li>
     *   <li>{@code total_stock = 0 OR sold_count + qty <= total_stock}——
     *       {@code total_stock = 0} 是「不限量」的约定必须放行，否则就是「加完不超总量」。</li>
     * </ol>
     *
     * @return 1 成功；0 表示库存不足或已沽清（调用方据此提示「仅剩 N 份」）
     */
    @Update("UPDATE dish_stock SET sold_count = sold_count + #{qty} "
            + "WHERE dish_id = #{dishId} AND stock_date = #{date} "
            + "AND soldout = 0 AND (total_stock = 0 OR sold_count + #{qty} <= total_stock)")
    int increaseSold(@Param("dishId") Long dishId, @Param("date") LocalDate date, @Param("qty") int qty);

    /**
     * 原子减已售（取消 / 退款回滚）。
     *
     * <p>{@code sold_count >= #{qty}} 是防负数的唯一手段。没有它，取消接口被重放两次
     * 就会把已售减成负数，之后 {@code totalStock - soldCount} 算出的「剩余」比总量还大，
     * 顾客看到「仅剩 120 份」而实际只有 100 份。
     *
     * @return 1 成功；0 表示已售不够减（重复回滚或数据异常）
     */
    @Update("UPDATE dish_stock SET sold_count = sold_count - #{qty} "
            + "WHERE dish_id = #{dishId} AND stock_date = #{date} AND sold_count >= #{qty}")
    int decreaseSold(@Param("dishId") Long dishId, @Param("date") LocalDate date, @Param("qty") int qty);

    /**
     * 设置沽清标记（CAS）。
     *
     * <p>{@code soldout <> #{soldout}} 让它变成「只有真的变了才算成功」：
     * 少了这个条件，并发十个沽清请求会十个都返回 1，于是写出十条沽清记录——
     * 顾客侧看不出问题，商家端一整天十条「沽清」就是脏数据。
     * 这条条件也正是「并发沽清只生效一次」的实现。
     *
     * @return 1 状态真的变了；0 表示已经是目标状态或记录不存在
     */
    @Update("UPDATE dish_stock SET soldout = #{soldout} "
            + "WHERE dish_id = #{dishId} AND stock_date = #{date} AND soldout <> #{soldout}")
    int setSoldout(@Param("dishId") Long dishId, @Param("date") LocalDate date,
                   @Param("soldout") int soldout);

    /**
     * 设置当日总量（含「不能把总量调到比已售还小」的原子校验）。
     *
     * <p>为什么这条也要放在 SQL：Service 先查一遍再判断是有窗口的。
     * 查到 {@code sold=3}、判断「10 ≥ 3 可以」之后再写，中间可能已经又卖出 8 份。
     * 一条语句判掉，影响行数为 0 就直接拒绝，不存在窗口。
     *
     * <p>{@code total_stock = 0 OR #{totalStock} = 0} 两个「不限量」口子都要放行：
     * 从限量改成不限量（新的 0）永远允许；从不限量改成限量时没有已售约束
     * （已售数在不限量期间照常累计，此时新总量小不小都合理，由商家自己判断）。
     *
     * @return 1 成功；0 表示新总量小于已售数（或记录不存在）
     */
    @Update("UPDATE dish_stock SET total_stock = #{totalStock} "
            + "WHERE dish_id = #{dishId} AND stock_date = #{date} "
            + "AND (#{totalStock} = 0 OR total_stock = 0 OR #{totalStock} >= sold_count)")
    int setTotalStock(@Param("dishId") Long dishId, @Param("date") LocalDate date,
                      @Param("totalStock") int totalStock);

    /**
     * 清掉某道菜在购物车里的所有行（沽清时用）。
     *
     * <p>为什么放这里而不是调 {@code CartService}：沽清是一个整体动作，
     * 购物车清理必须与沽清同事务、成败一致。而 CartService 是顾客侧的读写服务，
     * 它的方法自带业务假设（校验菜品是否在售、重算金额），在这里复用会把两个模块的
     * 规则缠在一起，改一处影响两处。一条定向 DELETE 更直白。
     *
     * @return 删掉的行数
     */
    @Update("DELETE FROM shopping_cart WHERE dish_id = #{dishId}")
    int clearCartByDish(@Param("dishId") Long dishId);

    /**
     * 归档：删掉指定日期之前的库存行。
     *
     * <p>{@code LIMIT} 是刻意的：一次性 DELETE 几十万行会长时间持锁，
     * 定时任务运行期间商家正在改库存，会被直接卡住。分批删把锁持有时间压到毫秒级，
     * 由调度方循环直到返回 0。
     *
     * @return 本次删除条数
     */
    @Update("DELETE FROM dish_stock WHERE stock_date < #{before} LIMIT #{limit}")
    int deleteBefore(@Param("before") LocalDate before, @Param("limit") int limit);

    /**
     * 归档配套：过期沽清记录一起清。
     * <p>不清的话记录表会比库存表涨得更快——每次沽清都写一条，而库存一天只有一道菜一行。
     */
    @Update("DELETE FROM stock_soldout_record WHERE stock_date < #{before} LIMIT #{limit}")
    int deleteSoldoutRecordsBefore(@Param("before") LocalDate before, @Param("limit") int limit);

    /**
     * 某天全部在售菜品的库存（含菜品名与上架状态）。
     *
     * <p>从 {@code dish} 出发 LEFT JOIN 而不是从 {@code dish_stock} 出发：
     * 商家要看「今天所有在售菜的库存」，某道菜今天还没有库存行时也该出现在列表里
     * （显示为待设置），而不是凭空消失。{@code deleted = 0} 排除逻辑删除的菜。
     */
    @Select("SELECT s.id AS stockId, d.id AS dishId, d.name AS dishName, d.status AS dishStatus, "
            + "d.price AS price, d.sort AS sort, "
            + "s.total_stock AS totalStock, s.sold_count AS soldCount, s.soldout AS soldout "
            + "FROM dish d "
            + "LEFT JOIN dish_stock s ON s.dish_id = d.id AND s.stock_date = #{date} "
            + "WHERE d.deleted = 0 "
            + "ORDER BY d.sort ASC, d.id ASC")
    List<DishStockRow> listRowsByDate(@Param("date") LocalDate date);

    /**
     * 查单道菜某天的库存行。
     * <p>返回实体而不是 Map：这里要 {@code totalStock / soldCount / soldout} 三个值，
     * 实体能省掉一堆 {@code (Integer) map.get("soldCount")} 式的强转。
     */
    @Select("SELECT * FROM dish_stock WHERE dish_id = #{dishId} AND stock_date = #{date} LIMIT 1")
    DishStock selectOneByDishAndDate(@Param("dishId") Long dishId, @Param("date") LocalDate date);

    /**
     * 批量查某天多道菜的库存（顾客端菜单页一次拿全）。
     * <p>{@code IN} 列表用 {@code foreach} 展开；长度上限由 service 的 {@code MAX_BATCH_SIZE} 控制，
     * 不能让调用方传一万个 id 进来。
     */
    @Select("<script>SELECT * FROM dish_stock WHERE stock_date = #{date} AND dish_id IN "
            + "<foreach collection='dishIds' item='id' open='(' separator=',' close=')'>#{id}</foreach>"
            + "</script>")
    List<DishStock> selectByDishIds(@Param("dishIds") List<Long> dishIds, @Param("date") LocalDate date);

    /**
     * 某天的沽清操作记录（带菜品名与操作人姓名）。
     * <p>按 id 倒序：最新的操作在最上面，符合「刚发生了什么」的阅读顺序。
     * 不用 {@code create_time} 排序是因为它秒精度，同一秒内的两条顺序不稳定。
     */
    @Select("SELECT r.id AS id, r.dish_id AS dishId, d.name AS dishName, r.stock_date AS stockDate, "
            + "r.action AS action, r.operator_id AS operatorId, e.name AS operatorName, "
            + "r.reason AS reason, r.create_time AS createTime "
            + "FROM stock_soldout_record r "
            + "LEFT JOIN dish d ON d.id = r.dish_id "
            + "LEFT JOIN employee e ON e.id = r.operator_id "
            + "WHERE r.stock_date = #{date} "
            + "ORDER BY r.id DESC")
    List<SoldoutRecordRow> listSoldoutRecords(@Param("date") LocalDate date);

    /**
     * 低库存预警：剩余少于阈值，且在售、未沽清。
     *
     * <p>四个条件缺一不可：
     * <ul>
     *   <li>{@code total_stock > 0}——不限量的菜没有「剩余」概念，不该进预警；</li>
     *   <li>{@code soldout = 0}——已沽清的菜预警没意义，商家早就知道了；</li>
     *   <li>{@code d.status = 1}——停售的菜不卖，剩多少都无所谓；</li>
     *   <li>{@code total_stock - sold_count < #{threshold}}——真正的判定。</li>
     * </ul>
     * 按剩余升序：商家看第一个就知道最该补哪道菜。
     */
    @Select("SELECT s.id AS stockId, d.id AS dishId, d.name AS dishName, d.status AS dishStatus, "
            + "d.price AS price, d.sort AS sort, "
            + "s.total_stock AS totalStock, s.sold_count AS soldCount, s.soldout AS soldout "
            + "FROM dish_stock s JOIN dish d ON d.id = s.dish_id "
            + "WHERE s.stock_date = #{date} AND d.deleted = 0 AND d.status = 1 "
            + "AND s.soldout = 0 AND s.total_stock > 0 "
            + "AND s.total_stock - s.sold_count < #{threshold} "
            + "ORDER BY (s.total_stock - s.sold_count) ASC, d.id ASC")
    List<DishStockRow> listLowStock(@Param("date") LocalDate date, @Param("threshold") int threshold);

    /**
     * 总览聚合：一条 SQL 出四个数。
     *
     * <p>分四条查就是四个一致性快照，「在售 20 道 + 沽清 3 道」和「总销量 214 份」
     * 会来自不同瞬间而对不上；商家看到自相矛盾的数字就会怀疑整页。
     *
     * <p>口径说明：
     * <ul>
     *   <li>在售 = 未手工沽清 且 (不限量 或 还没卖完)；</li>
     *   <li>已沽清 = 手工沽清 或 (限量 且 已卖完)——两种「点不了」在这里合并，
     *       因为商家问的是「今天有几道菜卖不了」；</li>
     *   <li>低库存 = 未沽清 且 限量 且 剩余 &lt; 阈值；</li>
     *   <li>总销量 = 当日全部 {@code sold_count} 之和。</li>
     * </ul>
     */
    @Select("SELECT "
            + "COUNT(CASE WHEN s.soldout = 0 AND (s.total_stock = 0 OR s.sold_count < s.total_stock) "
            + "           THEN 1 END) AS onSaleCount, "
            + "COUNT(CASE WHEN s.soldout = 1 OR (s.total_stock > 0 AND s.sold_count >= s.total_stock) "
            + "           THEN 1 END) AS soldoutCount, "
            + "COUNT(CASE WHEN s.soldout = 0 AND s.total_stock > 0 "
            + "           AND s.total_stock - s.sold_count < #{threshold} THEN 1 END) AS lowStockCount, "
            + "COALESCE(SUM(s.sold_count), 0) AS totalSold "
            + "FROM dish_stock s JOIN dish d ON d.id = s.dish_id "
            + "WHERE s.stock_date = #{date} AND d.deleted = 0 AND d.status = 1")
    StockOverviewRow selectOverview(@Param("date") LocalDate date, @Param("threshold") int threshold);
}
