package com.yunshan.stock.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 菜品日库存（沽清）：一道菜一天一行，{@code (dish_id, stock_date)} 上唯一。
 *
 * <p>为什么库存按天而不是一条累计记录：
 * <ol>
 *   <li>餐饮的「份数」是<b>当日备货量</b>，今天卖完的菜明天照常卖；不按天拆，
 *       昨天卖超的量会一路带到今天；</li>
 *   <li>商家回看「哪几天哪道菜不够卖」，按天的行直接就是答案；</li>
 *   <li>按天拆开，历史数据可以按日期整段归档（见 {@code StockScheduler}）。</li>
 * </ol>
 *
 * <p>两个数量字段口径必须分清，混了就必算错：
 * <ul>
 *   <li>{@code totalStock} 是<b>当日总量</b>，{@code 0} 表示不限量；</li>
 *   <li>{@code soldCount} 是<b>已售数量</b>，只由原子加减维护，不做「读-改-写」。</li>
 * </ul>
 * 「剩余」永远是算出来的 {@code totalStock - soldCount}，<b>不落库</b>——
 * 落了库就有第三个数与另外两个打架的可能，多一个可写列就多一处能写错。
 *
 * <p>{@code soldout} 只是<b>手工沽清</b>标记，不等于「卖完了」：
 * 卖完是算出来的（{@code totalStock > 0 && soldCount >= totalStock}），
 * 手工沽清是商家主动关的（备料不够、临时下架）。顾客侧表现一样（都不能下单），
 * 但商家端必须能分清——「为什么这道菜不能点了」的答案完全不同。
 *
 * <p>{@code uk_stock_dish_date} 是本模块的幂等底：初始化走「直接插，撞了回读」，
 * 不搞先 select 后 insert（后者在并发下有两个请求都插的窗口）。
 */
@Data
@TableName("dish_stock")
public class DishStock {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 菜品 id，对应 {@code dish.id}。 */
    private Long dishId;

    /** 库存日期（按天重置）。 */
    private LocalDate stockDate;

    /** 当日总量；0 表示不限量（商家不打算管这道菜的份数）。 */
    private Integer totalStock;

    /** 已售数量，配合 {@code DishStockMapper} 的原子 SQL 只做加减。 */
    private Integer soldCount;

    /** 是否手工沽清：1 是 / 0 否。 */
    private Integer soldout;

    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
