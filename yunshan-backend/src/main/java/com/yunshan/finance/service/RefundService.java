package com.yunshan.finance.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yunshan.common.constant.OrderStatus;
import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.common.util.MoneyUtils;
import com.yunshan.finance.entity.RefundRecord;
import com.yunshan.finance.mapper.RefundRecordMapper;
import com.yunshan.finance.vo.RefundRecordVO;
import com.yunshan.payment.entity.PaymentRecord;
import com.yunshan.payment.service.PaymentRecordService;
import com.yunshan.user.entity.Order;
import com.yunshan.user.mapper.OrderMapper;
import lombok.Data;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 退款（商家端 / 后台端共用）。
 *
 * <h3>一单只退一次，为什么用唯一索引而不是先查后插</h3>
 * <p>{@code refund_record} 上有 {@code uk_refund_order(order_id)}。做法是<b>直接 insert</b>，
 * 撞 {@code DuplicateKeyException} 就说明这单已经退过，抛明确错误给前端。
 * 「先 select 看有没有，没有才 insert」在并发下有窗口：两个店员同时点退款，
 * 两次 select 都查不到，然后都插进去了——结果就是同一单退了两笔钱。
 * 唯一索引把这件事交给数据库，事务隔离级别再低也挡得住。
 *
 * <p>冲突必须<b>分清是哪个键撞的</b>：{@code uk_refund_order} 是「重复退款」（业务错误，
 * 要拒绝），{@code uk_refund_no} 只是「退款单号重号」（跟业务无关，换一个号重试即可）。
 * 不区分会把「单号撞了」误报成「已退过款」——这正是订单号 bug 的同一个坑
 * （见 {@code UserOrderService#insertOrderWithNumberRetry}）。
 *
 * <h3>只退全款，为什么不做部分退款</h3>
 * <p>部分退款要把「一单一行流水」的模型改成「一单多行、每次校验剩余可退额」，
 * 那样 {@code uk_refund_order} 这个最强的一道防线就没了，防重只能靠应用层算余额——
 * 又回到并发窗口的问题。而当前业务的退款场景（拒单、菜没了、送不到）本来就是全额退，
 * 没有一笔是「退一半」。为了一个不存在的需求去拆掉防重模型，是明显的亏本买卖。
 * 真要做部分退款时，正确的做法是加 {@code refund_record.sequence} 并改成
 * {@code uk_refund_order_seq(order_id, sequence)} + 一列 {@code refundable_left}，
 * 而不是把唯一索引去掉。
 *
 * <h3>金额从哪来</h3>
 * <p>从 {@code payment_record} 取<b>实际收款额</b>，不取 {@code orders.amount}、
 * 更不取前端传参。订单上的 {@code amount} 是明细合计（原价），实付 = amount - 券 - 积分；
 * 用 amount 去退会让顾客多拿钱。前端根本不传金额（见 {@link com.yunshan.finance.dto.RefundApplyDTO}）。
 *
 * <h3>周边资源怎么归还</h3>
 * <p>券和积分不在这里直接操作，而是通过 {@link FinanceRefundHook} 交给各模块自己处理，
 * 保证财务模块能独立编译。回调注册在 {@code afterCommit}：事务没提交时去回查库
 * 是查不到这笔退款的。
 */
@Service
public class RefundService {

    private static final Logger log = LoggerFactory.getLogger(RefundService.class);

    /** 退款单号前缀。{@code RF} = Refund。 */
    private static final String REFUND_NO_PREFIX = "RF";
    private static final DateTimeFormatter REFUND_NO_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    /** 单号重试次数：4 位随机数同秒撞两次的概率已经很低，5 次足够。 */
    private static final int REFUND_NO_RETRY = 5;

    private static final int OPERATOR_TYPE_SHOP = 1;
    private static final int OPERATOR_TYPE_ADMIN = 2;

    private final RefundRecordMapper refundRecordMapper;
    private final OrderMapper orderMapper;
    private final PaymentRecordService paymentRecordService;

    /**
     * 退款后的周边归还扩展点。
     *
     * <p><b>没有实现类时 Spring 注入的是空列表，不会启动失败</b>——
     * 这是财务模块能被单独部署的前提。用 {@code List} 注入而不是 {@code ObjectProvider}
     * 或 {@code @Autowired(required=false)}：后两者要么多一层 API，要么在
     * 「一个实现都没有」时抛 NoSuchBeanDefinitionException。
     */
    private final List<FinanceRefundHook> refundHooks;

    public RefundService(RefundRecordMapper refundRecordMapper,
                         OrderMapper orderMapper,
                         PaymentRecordService paymentRecordService,
                         List<FinanceRefundHook> refundHooks) {
        this.refundRecordMapper = refundRecordMapper;
        this.orderMapper = orderMapper;
        this.paymentRecordService = paymentRecordService;
        // 防御性拷贝：注入进来的是 Spring 管理的集合，不排除别处会改它
        this.refundHooks = refundHooks == null ? Collections.<FinanceRefundHook>emptyList()
                : new ArrayList<>(refundHooks);
        log.info("退款模块就绪，已装配 {} 个退款后置钩子", this.refundHooks.size());
    }

    /**
     * 申请退款：写退款流水 + 把订单改成已退款（7），两步同生共死。
     *
     * <p><b>事务为什么必须覆盖两步</b>：只写了流水没改状态，这单在商家端还是「待接单」，
     * 店员会再点一次退款——第二次被唯一索引挡住，于是这单永远卡在「有退款流水但状态没变」，
     * 报表和订单页对不上。反过来只改状态没写流水，钱退了但没有凭证，对账查不出来。
     *
     * @param orderId      订单 id
     * @param reason       退款原因；为空时补默认文案，保证流水里永远有可读文字
     * @param operatorType 1 商家 / 2 后台；为空按 1 处理
     * @param operatorId   操作人 id，可为空（系统自动退款）
     * @return 落库后的退款记录（含退款单号），前端直接用这个单号回显
     */
    @Transactional(rollbackFor = Exception.class)
    public RefundRecordVO apply(Long orderId, String reason, Integer operatorType, Long operatorId) {
        if (orderId == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "请指定要退款的订单");
        }
        Order order = orderMapper.selectById(orderId);
        if (order == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "订单不存在（id=" + orderId + "），请刷新列表后重试");
        }
        assertRefundable(order);

        // 金额取实际收款额：订单 amount 是原价，用它退款会让顾客多拿券和积分的钱
        PaymentRecord payment = paymentRecordService.findByOrderId(orderId);
        if (payment == null || payment.getAmount() == null) {
            throw new BusinessException(ErrorCode.SERVER_ERROR,
                    "订单 " + order.getNumber() + " 缺少支付流水，退款金额无法确定。"
                            + "请先在后台核对这笔支付，不要手工改单");
        }
        BigDecimal refundAmount = MoneyUtils.normalize(payment.getAmount());
        if (refundAmount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "订单 " + order.getNumber() + " 的支付流水金额为 " + refundAmount.toPlainString()
                            + "，无需退款。请核对支付流水");
        }

        int type = operatorType == null ? OPERATOR_TYPE_SHOP
                : (operatorType == OPERATOR_TYPE_ADMIN ? OPERATOR_TYPE_ADMIN : OPERATOR_TYPE_SHOP);
        String finalReason = (reason == null || reason.trim().isEmpty()) ? "商家退款" : reason.trim();
        if (finalReason.length() > 255) {
            finalReason = finalReason.substring(0, 255);
        }

        RefundRecord record = insertRefundRecord(order, refundAmount, finalReason, type, operatorId);

        // 状态只走 CAS：这里不判断「当前是几」，而是让数据库的 WHERE 去判断。
        // 两条 SQL 分别覆盖 (3,4) 与 2，谁命中谁生效；两条都没命中说明状态已被别人改走。
        String cancelReason = "退款：" + finalReason;
        int rows = orderMapper.rejectAndRefund(orderId, cancelReason);
        if (rows == 0) {
            rows = orderMapper.refundInProgress(orderId, cancelReason);
        }
        if (rows != 1) {
            // 抛异常会让整笔退款回滚（含刚插入的退款流水），不会留下"退了钱但单还在跑"的脏数据。
            // 回读一次只为把"现在是什么状态"写进提示——这里已经确定要失败了，多查一次不影响正确性。
            Order latest = orderMapper.selectById(orderId);
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "退款未生效：订单 " + order.getNumber() + " 的状态刚刚被改成了「"
                            + OrderStatus.nameOf(latest == null ? null : latest.getStatus())
                            + "」，请刷新后确认。这笔退款没有扣出任何钱");
        }

        log.info("退款成功 orderId={} number={} refundNo={} amount={} operator={}/{} reason={}",
                orderId, order.getNumber(), record.getRefundNo(), refundAmount,
                type, operatorId, finalReason);

        notifyHooksAfterCommit(orderId);
        return toVO(record);
    }

    /**
     * 可退状态校验。<b>只认 2/3/4</b>，每个状态给一句能照着做的话。
     *
     * <p>为什么不是一句笼统的「当前状态不可退款」：操作员看到那句话还是不知道该干什么。
     * 1 待付款该等超时、5 已完成该走售后、7 已退款该去查流水——三条完全不同的下一步。
     */
    private void assertRefundable(Order order) {
        int status = order.getStatus() == null ? -1 : order.getStatus();
        switch (status) {
            case OrderStatus.PENDING_ACCEPT:
            case OrderStatus.ACCEPTED:
            case OrderStatus.DELIVERING:
                return;
            case OrderStatus.PENDING_PAY:
                throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                        "订单 " + order.getNumber() + " 还没付款，没有钱可退；"
                                + "超时 15 分钟会自动取消，不需要手工处理");
            case OrderStatus.COMPLETED:
                throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                        "订单 " + order.getNumber() + " 已完成，不能走退款；"
                                + "顾客要求退钱请走售后流程，由后台人工处理");
            case OrderStatus.CANCELLED:
                throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                        "订单 " + order.getNumber() + " 已取消，从未收款，不需要退款");
            case OrderStatus.REFUNDED:
                throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                        "这一单已经退过款了，不要重复操作。"
                                + "如要确认退款去向，请在退款记录里查单号");
            default:
                throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                        "订单 " + order.getNumber() + " 当前状态为「" + OrderStatus.nameOf(status)
                                + "」，不在可退款范围内（只有待接单 / 已接单 / 派送中可退）");
        }
    }

    /**
     * 插退款流水，退款单号撞了就换号重试；撞 {@code uk_refund_order} 直接判定为重复退款。
     *
     * <p>单号规则 {@code RF + yyyyMMddHHmmss + 4 位随机}：秒级时间戳保证单号可读、可按时间排序，
     * 4 位随机覆盖同一秒内的并发。**不追求全局唯一**——唯一性由 {@code uk_refund_no} 保证，
     * 生成器只要"大概率不撞 + 撞了能重试"就够了。
     */
    private RefundRecord insertRefundRecord(Order order, BigDecimal amount, String reason,
                                            int operatorType, Long operatorId) {
        for (int attempt = 0; attempt <= REFUND_NO_RETRY; attempt++) {
            RefundRecord record = new RefundRecord();
            record.setOrderId(order.getId());
            record.setOrderNumber(order.getNumber());
            record.setAmount(amount);
            record.setReason(reason);
            record.setOperatorType(operatorType);
            record.setOperatorId(operatorId);
            record.setRefundNo(generateRefundNo());
            try {
                refundRecordMapper.insert(record);
                return record;
            } catch (DuplicateKeyException e) {
                // 必须区分是哪个唯一键撞的：一个要拒绝，一个要重试
                if (isDuplicateRefund(e)) {
                    log.warn("重复退款被拒 orderId={} 已有退款流水", order.getId());
                    throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                            "这一单已经退过款了，不要重复操作。退款单号请到退款记录里查");
                }
                if (isDuplicateRefundNo(e)) {
                    // 单号重号：纯技术冲突，换号重试，对用户完全透明
                    log.warn("退款单号撞号 refundNo={} 第 {} 次重试", record.getRefundNo(), attempt + 1);
                    continue;
                }
                // 驱动/版本差异导致拿不到键名时，用订单 id 回查兜底判断
                RefundRecord existing = findByOrderId(order.getId());
                if (existing != null) {
                    log.warn("重复退款被拒（按订单回查确认） orderId={}", order.getId());
                    throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                            "这一单已经退过款了，不要重复操作。退款单号请到退款记录里查");
                }
                log.error("退款流水插入失败 orderId={} refundNo={}", order.getId(), record.getRefundNo(), e);
                throw new BusinessException(ErrorCode.SERVER_ERROR, "退款记录写入失败，请稍后重试");
            }
        }
        throw new BusinessException(ErrorCode.SERVER_ERROR,
                "退款单号连续 " + (REFUND_NO_RETRY + 1) + " 次重复，请稍后再试");
    }

    /** 撞的是「一单只退一次」那把锁。 */
    private boolean isDuplicateRefund(DuplicateKeyException e) {
        String msg = e.getMessage() == null ? "" : e.getMessage().toLowerCase();
        return msg.contains("uk_refund_order");
    }

    /** 撞的是退款单号那把锁。 */
    private boolean isDuplicateRefundNo(DuplicateKeyException e) {
        String msg = e.getMessage() == null ? "" : e.getMessage().toLowerCase();
        return msg.contains("uk_refund_no");
    }

    private RefundRecord findByOrderId(Long orderId) {
        List<RefundRecord> list = refundRecordMapper.selectList(
                new LambdaQueryWrapper<RefundRecord>().eq(RefundRecord::getOrderId, orderId).last("LIMIT 1"));
        return list.isEmpty() ? null : list.get(0);
    }

    /** {@code RF} + yyyyMMddHHmmss + 4 位随机数字。 */
    private String generateRefundNo() {
        String time = LocalDateTime.now().format(REFUND_NO_TIME);
        int random = ThreadLocalRandom.current().nextInt(1000, 10000);
        return REFUND_NO_PREFIX + time + random;
    }

    /**
     * 退款主体成功后再通知券/积分模块归还资源。
     *
     * <p>放在 {@code afterCommit}：事务未提交时实现方回查库查不到这笔退款，
     * 会把券退到「一张并不存在的退款」上。这是 {@code OrderNotifier} 同一个坑。
     *
     * <p><b>单个钩子失败不影响其他钩子，也不影响退款结果</b>：钱已经退了，
     * 券没退回去只是少退一张券，不该把整笔交易回滚，更不该让接口报错。
     * 失败记 error 日志，留给补偿任务（日志里带 orderId 足够人工补）。
     */
    private void notifyHooksAfterCommit(final Long orderId) {
        if (refundHooks.isEmpty()) {
            return;
        }
        Runnable task = new Runnable() {
            @Override
            public void run() {
                for (FinanceRefundHook hook : refundHooks) {
                    try {
                        hook.onRefund(orderId);
                    } catch (Exception e) {
                        log.error("退款后置钩子执行失败 orderId={} hook={}，需人工补偿",
                                orderId, hook.getClass().getName(), e);
                    }
                }
            }
        };
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            // 没有事务上下文（例如测试里直接调用）：直接执行，免得钩子永远不触发
            task.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                task.run();
            }
        });
    }

    /**
     * 区间内的退款记录，按退款时间倒序。
     *
     * <p>时间用半开区间 {@code [from 00:00, to+1 00:00)}，不用 {@code DATE(create_time) = ?}：
     * 后者对列套函数，{@code idx_refund_time} 直接失效。
     */
    public List<RefundRecordVO> listByRange(LocalDate from, LocalDate to) {
        LocalDate start = from == null ? LocalDate.now() : from;
        LocalDate end = to == null ? start : to;
        List<RefundRecord> records = refundRecordMapper.selectList(
                new LambdaQueryWrapper<RefundRecord>()
                        .ge(RefundRecord::getCreateTime, start.atStartOfDay())
                        .lt(RefundRecord::getCreateTime, end.plusDays(1).atStartOfDay())
                        .orderByDesc(RefundRecord::getCreateTime)
                        .orderByDesc(RefundRecord::getId));
        List<RefundRecordVO> result = new ArrayList<>(records.size());
        for (RefundRecord record : records) {
            result.add(toVO(record));
        }
        return result;
    }

    /**
     * 区间退款统计：总额 / 笔数 / 平均退款额。
     *
     * <p>平均值在这里用 {@code BigDecimal} 算（2 位、HALF_UP），不在 SQL 里 {@code AVG}：
     * 金额的除法口径全项目只允许有一份实现，报表页和退款页必须给出同一个「平均」。
     */
    public RefundStats stats(LocalDate from, LocalDate to) {
        LocalDate start = from == null ? LocalDate.now() : from;
        LocalDate end = to == null ? start : to;
        if (end.isBefore(start)) {
            LocalDate swap = start;
            start = end;
            end = swap;
        }
        Map<String, Object> row = refundRecordMapper.sumByRange(start, end);
        int count = row == null ? 0 : intOf(row.get("refundCount"));
        BigDecimal total = row == null ? MoneyUtils.zero() : MoneyUtils.normalize(decimalOf(row.get("totalAmount")));
        RefundStats stats = new RefundStats();
        stats.setFrom(start);
        stats.setTo(end);
        stats.setRefundCount(count);
        stats.setTotalAmount(total);
        stats.setAvgAmount(count == 0 ? MoneyUtils.zero()
                : total.divide(BigDecimal.valueOf(count), 2, RoundingMode.HALF_UP));
        return stats;
    }

    /** 记录 → 展示对象，顺手把 operatorType 翻成中文。 */
    public RefundRecordVO toVO(RefundRecord record) {
        RefundRecordVO vo = new RefundRecordVO();
        vo.setId(record.getId());
        vo.setOrderId(record.getOrderId());
        vo.setOrderNumber(record.getOrderNumber());
        vo.setAmount(MoneyUtils.normalize(record.getAmount()));
        vo.setReason(record.getReason());
        vo.setOperatorType(record.getOperatorType());
        vo.setOperatorTypeText(operatorTypeText(record.getOperatorType()));
        vo.setOperatorId(record.getOperatorId());
        vo.setRefundNo(record.getRefundNo());
        vo.setCreateTime(record.getCreateTime());
        return vo;
    }

    private String operatorTypeText(Integer operatorType) {
        if (operatorType == null) {
            return "未知";
        }
        switch (operatorType) {
            case 1:
                return "商家";
            case 2:
                return "后台";
            case 3:
                return "系统";
            default:
                return "未知(" + operatorType + ")";
        }
    }

    private static int intOf(Object value) {
        if (value == null) {
            return 0;
        }
        if (value instanceof Number) {
            return ((Number) value).intValue();
        }
        return Integer.parseInt(value.toString().trim());
    }

    private static BigDecimal decimalOf(Object value) {
        if (value == null) {
            return BigDecimal.ZERO;
        }
        if (value instanceof BigDecimal) {
            return (BigDecimal) value;
        }
        if (value instanceof Number) {
            return new BigDecimal(value.toString());
        }
        return new BigDecimal(value.toString().trim());
    }

    /**
     * 退款统计结果。
     *
     * <p>作为嵌套类放在 Service 里而不是单独建 VO 文件：它只在这一个接口出现一次，
     * 也不需要单独演化。真正要长期维护的展示对象（退款记录、日对账、报表）才单独建类。
     */
    @Data
    public static class RefundStats {
        private LocalDate from;
        private LocalDate to;
        /** 退款笔数。 */
        private Integer refundCount;
        /** 退款总额。 */
        private BigDecimal totalAmount;
        /** 平均每笔退款额；无退款时为 0.00。 */
        private BigDecimal avgAmount;
    }
}
