package com.yunshan.member.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 积分流水：每一笔变动都要能追溯（谁、哪一单、变了多少、变完剩多少）。
 *
 * <p><b>这张表不只是日志，它还是幂等闸门</b>：
 * {@code uk_points_order_type(order_id, type)} 让「同一订单的同一种积分变动」在库层面
 * 只可能存在一条。发积分的代码因此可以「直接 insert，撞唯一索引就当已经发过」，
 * 不需要先 select 再 insert —— 后者在并发下必然有窗口（两个请求都查到没有，都插）。
 *
 * <p><b>为什么 balance_after 要落库</b>：对账时最怕「流水加起来和余额对不上」。
 * 有了变动后余额这一列，任何一个时间点都能自证：
 * 相邻两行的 {@code balance_after} 之差必须等于下一行的 {@code change_amount}。
 * 所以每笔变动写完后都要回填这个值，不能用 0 糊过去。
 *
 * <p>{@code order_id} 允许为 NULL（后台手动调整、积分兑换没有订单），
 * MySQL 唯一索引允许多个 NULL —— 这正是「可空唯一列写 NULL 不写空串」的原因：
 * 空串在唯一索引里只能存在一条，第二笔手动调整就会撞车。
 */
@Data
@TableName("user_points_log")
public class UserPointsLog {

    /** 流水类型：下单获得（唯一会被 refundPoints 反向扣回的类型）。 */
    public static final int TYPE_EARN = 1;
    /** 流水类型：消耗（下单抵扣 / 积分兑换）。 */
    public static final int TYPE_CONSUME = 2;
    /** 流水类型：退款扣回。 */
    public static final int TYPE_REFUND = 3;
    /** 流水类型：管理员手动调整（delta 可正可负）。 */
    public static final int TYPE_ADJUST = 4;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    /** 变动值：正为获得，负为消耗。 */
    private Integer changeAmount;

    /** 变动后余额，用于逐行对账。 */
    private Integer balanceAfter;

    /** 见本类的 TYPE_* 常量。 */
    private Integer type;

    /** 关联订单；兑换/后台调整等无订单场景为 NULL。 */
    private Long orderId;

    private String remark;

    private LocalDateTime createTime;

    /** 类型的中文名（前端与导出用，避免各处重复写 if）。 */
    public static String typeText(Integer type) {
        if (type == null) {
            return "未知";
        }
        switch (type) {
            case TYPE_EARN:
                return "下单获得";
            case TYPE_CONSUME:
                return "积分消耗";
            case TYPE_REFUND:
                return "退款扣回";
            case TYPE_ADJUST:
                return "管理员调整";
            default:
                return "未知";
        }
    }
}
