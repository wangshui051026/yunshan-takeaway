package com.yunshan.delivery.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 骑手（配送员）。
 *
 * <p>这张表同时承担两个职责，理解这一点才能看懂后面的规则：
 * <ol>
 *   <li><b>名册</b>：谁在店里干活、电话多少、评分多少；</li>
 *   <li><b>负载计数器</b>：{@code current_orders} 是「手上还有几单没送完」。</li>
 * </ol>
 *
 * <p>为什么负载放在骑手表上而不是每次现算：
 * 派单要在毫秒级挑人，如果每次都 {@code COUNT(delivery_task WHERE status IN (2,3))}，
 * 高峰期几十单同时来就会把这句 count 打成热点。放一个计数字段，
 * 用原子 SQL {@code current_orders = current_orders + 1} 维护，读的时候零成本。
 * <b>代价</b>：计数必须和任务状态永远同步，所以增减只能走 {@code RiderMapper} 里的
 * 原子语句，任何地方都不许 {@code selectById} 之后 {@code setCurrentOrders(x)} 再写回去——
 * 那是「先查后改」，并发下必然丢更新。
 *
 * <p>{@code status} 的三个值见下面的常量：1 空闲、2 配送中、3 离线。
 * <b>1 和 2 都算「在线」</b>：区别只是现在有没有单在跑，而「能不能接新单」由
 * {@code current_orders < MAX_LOAD} 决定，不由 status 决定。所以刚接一单的骑手
 * status 会变成 2，但只要还没接满 5 单，他依然可以被派单。
 */
@Data
@TableName("rider")
public class Rider {

    /** 1 空闲：在线，手上没单（或刚送完）。 */
    public static final int STATUS_IDLE = 1;
    /** 2 配送中：在线，手上有单没送完。 */
    public static final int STATUS_DELIVERING = 2;
    /** 3 离线：下班了，不参与派单。 */
    public static final int STATUS_OFFLINE = 3;

    /**
     * 单个骑手同时最多背几单。
     *
     * <p>5 是课程设计场景下的经验值：再多就送不过来了，超时投诉比少接单更亏。
     * 这个上限只在这里定义一次，Service 与 SQL 都引用它，避免「代码里写 5、
     * 数据库里按 6 算」这种两处口径。
     */
    public static final int MAX_LOAD = 5;

    @TableId(type = IdType.AUTO)
    private Long id;
    private String name;
    private String phone;

    /** 1 空闲 2 配送中 3 离线，见本类常量。 */
    private Integer status;

    /** 当前在手单数（未送达的配送任务数），只能由原子 SQL 增减。 */
    private Integer currentOrders;

    /** 累计完成单数，只增不减（送达时 +1）。 */
    private Integer totalOrders;

    /** 评分 0–5，默认 5.00；由顾客评价汇总，本模块只读不改。 */
    private BigDecimal rating;

    @TableLogic
    private Integer deleted;

    private LocalDateTime createTime;
    private LocalDateTime updateTime;

    /** 状态文案：给前端直接显示，避免每个页面各写一份映射。 */
    public static String nameOf(Integer status) {
        if (status == null) {
            return "未知状态(空)";
        }
        switch (status) {
            case STATUS_IDLE:
                return "空闲";
            case STATUS_DELIVERING:
                return "配送中";
            case STATUS_OFFLINE:
                return "离线";
            default:
                return "未知状态(" + status + ")";
        }
    }

    /** 是否在线：只要没下班就算在线，能不能接单另看负载。 */
    public static boolean isOnline(Integer status) {
        return status != null && status != STATUS_OFFLINE;
    }
}
