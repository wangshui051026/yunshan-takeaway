package com.yunshan.stock.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 沽清操作记录：谁、在哪天、把哪道菜、沽清还是恢复、为什么。
 *
 * <p>为什么单独建记录表，而不是只在 {@code dish_stock.soldout} 留个 1：
 * <ol>
 *   <li>沽清是<b>对顾客可见的经营动作</b>——顾客点不到菜会去问客服。
 *       没有记录，「昨天 18:20 谁把红烧肉关掉的」就永远查不出来；</li>
 *   <li>一天里可以「沽清 → 恢复 → 再沽清」。{@code dish_stock} 只有一个布尔位，
 *       只能看到最终状态，看不到中间发生过几次；</li>
 *   <li>本模块的 Controller 在 {@code com.yunshan.stock.controller} 下，
 *       不在 {@code ShopAuditAspect} 的切点范围内（切点只扫
 *       {@code com.yunshan.shop.controller}），这张表就是它自带的审计留痕。</li>
 * </ol>
 *
 * <p>表上没有唯一索引，也<b>不该有</b>：这是日志表，同一天同一道菜沽清两次
 * （先恢复再沽清）本就该留两条。唯一性由 service 层的 CAS 保证——
 * 并发多个请求里只有一个能把 {@code soldout} 从 0 改成 1，也就只有一个会写记录，
 * 这正是「并发沽清只生效一次」的实现方式。
 */
@Data
@TableName("stock_soldout_record")
public class StockSoldoutRecord {

    /** action = 1：沽清（关掉这道菜）。 */
    public static final int ACTION_SOLDOUT = 1;

    /** action = 2：恢复售卖。 */
    public static final int ACTION_RESTORE = 2;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long dishId;

    /** 对应 dish_stock.stock_date，用它把记录和当天的库存行对齐。 */
    private LocalDate stockDate;

    /** 1 沽清 / 2 恢复，取值见 {@link #ACTION_SOLDOUT} / {@link #ACTION_RESTORE}。 */
    private Integer action;

    /** 操作人（商家员工 id）；系统或定时任务触发的动作为 null。 */
    private Long operatorId;

    /** 沽清原因（如「备料用完了」）；恢复时为 null。 */
    private String reason;

    private LocalDateTime createTime;
}
