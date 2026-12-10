package com.yunshan.finance.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 退款流水（一次退款一行，永久留档）。
 *
 * <p><b>为什么要有独立的退款流水表</b>：订单表上的 {@code status=7} 只能说明
 * 「这一单退过」，说不出「哪天退的、退了多少、谁批的、什么原因」。财务按天对账要回答的是
 * 「今天流出多少钱」，只有带时间戳的流水能回答；状态字段没有时间轴，回溯不了。
 *
 * <p><b>两条唯一索引各守一件事，不能合并</b>：
 * <ul>
 *   <li>{@code uk_refund_order(order_id)}：<b>一单只能退一次</b>。重复退款是实打实的
 *       双倍资金损失，靠这个索引在数据库层兜死，而不是靠应用层「先查有没有」——
 *       后者在并发下有窗口，两个请求都能查不到然后都往里插。</li>
 *   <li>{@code uk_refund_no(refund_no)}：退款单号唯一。撞了只是重号，换一个再插即可，
 *       与业务无关。</li>
 * </ul>
 * 两层约束撞起来必须区分，否则会把「单号重复」误报成「已退过款」。
 * 这和订单号撞号的教训同源（见 {@code UserOrderService#insertOrderWithNumberRetry}）。
 *
 * <p><b>金额与订单号都是快照</b>：订单后续被改、菜品被删、订单号规则变更，
 * 都不该影响历史退款凭证的可读性。财务凭证一旦落库就不再 JOIN 现算。
 */
@Data
@TableName("refund_record")
public class RefundRecord {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 订单 id。{@code uk_refund_order} 的载体，一单一行。 */
    private Long orderId;

    /** 订单号快照：对账时不 JOIN orders 也能直接给人看。 */
    private String orderNumber;

    /**
     * 退款金额。
     *
     * <p>本项目<b>只退全款</b>（见 {@code RefundService} 类注释），取值来自实际收款额，
     * 不接受前端传入金额——部分退款会把「一单一行」的模型撑破。
     */
    private BigDecimal amount;

    /** 退款原因，来自申请方原话。不做枚举收敛，因为「退款原因 TOP」统计的就是原话分布。 */
    private String reason;

    /** 1 商家 2 后台 3 系统超时。区分责任方，退款率分端看才看得出是谁在退。 */
    private Integer operatorType;

    /** 操作人 id（商家员工 id / 后台账号 id）。系统自动退款为 null。 */
    private Long operatorId;

    /** 退款单号：{@code RF} + yyyyMMddHHmmss + 4 位随机。 */
    private String refundNo;

    /**
     * 退款时间。
     *
     * <p>由数据库 {@code DEFAULT CURRENT_TIMESTAMP} 落值，<b>不</b>在应用侧赋值：
     * 对账按这一列切天，多台应用机时钟不一致时会把同一笔钱切到两个日期里。
     */
    private LocalDateTime createTime;
}
