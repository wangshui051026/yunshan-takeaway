package com.yunshan.user.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yunshan.common.constant.OrderStatus;
import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.common.util.MoneyUtils;
import com.yunshan.mock.MockPayComponent;
import com.yunshan.mock.MockPayResult;
import com.yunshan.payment.entity.PaymentRecord;
import com.yunshan.payment.service.PaymentRecordService;
import com.yunshan.shop.entity.Dish;
import com.yunshan.shop.entity.Setmeal;
import com.yunshan.shop.mapper.DishMapper;
import com.yunshan.shop.mapper.SetmealMapper;
import com.yunshan.shop.service.FlavorService;
import com.yunshan.shop.service.ShopConfigService;
import com.yunshan.user.dto.OrderItemDTO;
import com.yunshan.user.dto.OrderSubmitDTO;
import com.yunshan.user.entity.AddressBook;
import com.yunshan.user.entity.Order;
import com.yunshan.user.entity.OrderDetail;
import com.yunshan.common.util.CursorUtils;
import com.yunshan.common.vo.CursorPage;
import com.yunshan.user.mapper.OrderDetailMapper;
import com.yunshan.user.mapper.OrderMapper;
import com.yunshan.user.vo.OrderSubmitVO;
import com.yunshan.user.vo.PayVO;
import com.yunshan.websocket.OrderNotifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 下单与支付（核心链路 U-06 → U-07）。
 *
 * <p>三条不可妥协的规则：
 * <ol>
 *   <li>金额只信后端：明细价一律从 DB 取，前端传的合计只用来做篡改检测；</li>
 *   <li>状态只走 CAS：{@code WHERE id=? AND status=期望态}，影响行数不为 1 就失败；</li>
 *   <li>幂等：下单靠 idempotency_key 唯一索引，支付靠 payment_record.order_id 唯一索引。</li>
 * </ol>
 */
@Service
public class UserOrderService {

    private static final Logger log = LoggerFactory.getLogger(UserOrderService.class);
    private static final DateTimeFormatter NUMBER_TS = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final OrderMapper orderMapper;
    private final OrderDetailMapper orderDetailMapper;
    private final AddressService addressService;
    private final DishMapper dishMapper;
    private final SetmealMapper setmealMapper;
    private final FlavorService flavorService;
    private final CartService cartService;
    private final PaymentRecordService paymentRecordService;
    private final MockPayComponent mockPayComponent;
    private final ShopConfigService shopConfigService;
    private final OrderNotifier orderNotifier;
    private final ReviewService reviewService;

    public UserOrderService(OrderMapper orderMapper, OrderDetailMapper orderDetailMapper,
                            AddressService addressService, DishMapper dishMapper, SetmealMapper setmealMapper,
                            FlavorService flavorService,
                            CartService cartService, PaymentRecordService paymentRecordService,
                            MockPayComponent mockPayComponent, ShopConfigService shopConfigService,
                            OrderNotifier orderNotifier, ReviewService reviewService) {
        this.orderMapper = orderMapper;
        this.orderDetailMapper = orderDetailMapper;
        this.addressService = addressService;
        this.dishMapper = dishMapper;
        this.setmealMapper = setmealMapper;
        this.flavorService = flavorService;
        this.cartService = cartService;
        this.paymentRecordService = paymentRecordService;
        this.mockPayComponent = mockPayComponent;
        this.shopConfigService = shopConfigService;
        this.orderNotifier = orderNotifier;
        this.reviewService = reviewService;
    }

    @Transactional
    public OrderSubmitVO submit(Long userId, OrderSubmitDTO dto) {
        String idemKey = trimToNull(dto.getIdempotencyKey());
        if (idemKey != null) {
            Order existing = findByIdempotencyKey(idemKey);
            if (existing != null) {
                assertOwner(existing, userId);
                return new OrderSubmitVO(existing.getId(), existing.getNumber(),
                        existing.getAmount(), existing.getStatus(), true);
            }
        }

        // 传了地址 id 就校验归属，没传就落到默认地址（小程序结算页可以不传）
        AddressBook address = addressService.requireUsable(userId, dto.getAddressBookId());

        BigDecimal total = MoneyUtils.zero();
        List<OrderDetail> details = new ArrayList<>();
        for (OrderItemDTO item : dto.getItems()) {
            OrderDetail detail = item.getSetmealId() != null
                    ? buildSetmealDetail(item)
                    : buildDishDetail(item);
            details.add(detail);
            total = MoneyUtils.add(total, detail.getAmount());
        }

        if (total.compareTo(MoneyUtils.zero()) <= 0) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "订单金额必须大于 0");
        }
        if (dto.getAmount() != null && !MoneyUtils.sameAmount(total, dto.getAmount())) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "订单金额校验失败：页面金额 " + MoneyUtils.format(dto.getAmount())
                            + "，实际应付 " + MoneyUtils.format(total) + "，请刷新菜单后重试");
        }

        Order order = new Order();
        order.setNumber(generateOrderNumber());
        order.setStatus(OrderStatus.PENDING_PAY);
        order.setUserId(userId);
        order.setAddressBookId(address.getId());
        order.setConsignee(address.getConsignee());
        order.setPhone(address.getPhone());
        order.setAddress(address.fullAddress());
        order.setAmount(total);
        order.setRemark(dto.getRemark());
        order.setPayMethod(dto.getPayMethod());
        order.setOrderTime(LocalDateTime.now());
        order.setIdempotencyKey(idemKey);

        try {
            orderMapper.insert(order);
        } catch (DuplicateKeyException e) {
            // 并发下同一幂等键同时插入，后到者回读已有订单
            Order existing = findByIdempotencyKey(idemKey);
            if (existing != null) {
                assertOwner(existing, userId);
                return new OrderSubmitVO(existing.getId(), existing.getNumber(),
                        existing.getAmount(), existing.getStatus(), true);
            }
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "订单提交失败，请重试");
        }

        for (OrderDetail detail : details) {
            detail.setOrderId(order.getId());
            orderDetailMapper.insert(detail);
        }

        if (Boolean.TRUE.equals(dto.getClearCart())) {
            cartService.clear(userId);
        }
        log.info("下单成功 orderId={} number={} amount={} items={}",
                order.getId(), order.getNumber(), total, details.size());
        return new OrderSubmitVO(order.getId(), order.getNumber(), total, order.getStatus(), false);
    }

    @Transactional
    public PayVO pay(Long userId, Long orderId, Integer payMethod, String idempotencyKey) {
        Order order = orderMapper.selectById(orderId);
        if (order == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "订单不存在");
        }
        assertOwner(order, userId);

        // 已支付：幂等返回，不重复扣款
        if (order.getStatus() == OrderStatus.PENDING_ACCEPT) {
            PaymentRecord paid = paymentRecordService.findByOrderId(orderId);
            if (paid == null) {
                throw new BusinessException(ErrorCode.SERVER_ERROR, "订单已支付但缺少支付流水，请联系管理员");
            }
            return new PayVO(orderId, order.getNumber(), paid.getPayNo(), paid.getTradeNo(),
                    paid.getAmount(), order.getStatus(), true);
        }

        if (order.getStatus() != OrderStatus.PENDING_PAY) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "当前订单状态为「" + OrderStatus.nameOf(order.getStatus()) + "」，不能支付");
        }

        // 兜底超时判定：定时任务可能还没跑到这一单
        int timeoutMinutes = shopConfigService.getInt("order.timeout.minutes", 15);
        if (order.getOrderTime() != null
                && order.getOrderTime().plusMinutes(timeoutMinutes).isBefore(LocalDateTime.now())) {
            int cancelled = orderMapper.cancelUnpaid(orderId, "超时未支付，自动取消");
            if (cancelled == 1) {
                log.info("支付时发现订单已超时，转已取消 orderId={}", orderId);
                throw new BusinessException(ErrorCode.BUSINESS_ERROR, "订单已超时关闭，请重新下单");
            }
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "订单状态已变更，请刷新后重试");
        }

        Integer method = payMethod == null ? (order.getPayMethod() == null ? 1 : order.getPayMethod()) : payMethod;
        MockPayResult payResult = mockPayComponent.pay(order.getNumber(), order.getAmount(), method);
        if (!payResult.isSuccess()) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, payResult.getMessage());
        }

        int rows;
        try {
            PaymentRecord record = new PaymentRecord();
            record.setOrderId(orderId);
            record.setOrderNumber(order.getNumber());
            record.setPayNo(payResult.getPayNo());
            record.setTradeNo(payResult.getTradeNo());
            record.setAmount(order.getAmount());
            record.setPayMethod(method);
            record.setStatus(1);
            record.setPayTime(LocalDateTime.now());
            record.setIdempotencyKey(trimToNull(idempotencyKey));
            paymentRecordService.save(record);

            rows = orderMapper.paySuccess(orderId, method);
        } catch (DuplicateKeyException e) {
            // 并发重复支付：唯一索引挡住了第二条流水，回读已成功的记录
            PaymentRecord paid = paymentRecordService.findByOrderId(orderId);
            if (paid != null) {
                return new PayVO(orderId, order.getNumber(), paid.getPayNo(), paid.getTradeNo(),
                        paid.getAmount(), OrderStatus.PENDING_ACCEPT, true);
            }
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "支付失败，请重试");
        }

        if (rows != 1) {
            // 状态已被别人改走（超时取消/重复支付），整笔事务回滚，流水不留
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "订单状态已变更，支付未生效");
        }

        log.info("支付成功 orderId={} number={} payNo={} amount={}",
                orderId, order.getNumber(), payResult.getPayNo(), order.getAmount());

        // 事务提交后再推送：否则回滚了商家会收到一笔不存在的单
        Order paid = orderMapper.selectById(orderId);
        Runnable notify = () -> orderNotifier.newOrder(paid);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    notify.run();
                }
            });
        } else {
            notify.run();
        }

        return new PayVO(orderId, order.getNumber(), payResult.getPayNo(), payResult.getTradeNo(),
                order.getAmount(), OrderStatus.PENDING_ACCEPT, false);
    }

    /**
     * 我的订单（游标分页）。
     *
     * <p>原来这里是 {@code LIMIT 200} 硬上限 —— 订单超过 200 笔后，
     * 更早的订单在前端<b>静默消失</b>，不报错、就是看不到。这是最危险的一类缺陷：
     * 用户会以为系统丢了数据，而日志里什么都没有。
     *
     * <p>改成游标分页后：不设总量上限，但每次只取一页，翻多少有多少。
     *
     * @param statuses 状态集合（可空）。小程序「进行中」要同时看 3 已接单和 4 派送中，
     *                 单个 status 参数表达不了；用集合比让前端发两次请求再合并更正确
     *                 —— 合并会打乱游标顺序。
     * @param cursor   上一页返回的 nextCursor；首次不传
     */
    public CursorPage<Order> list(Long userId, java.util.Collection<Integer> statuses,
                                 String cursor, Integer size) {
        int pageSize = CursorUtils.normalizeSize(size);
        CursorUtils.Cursor c = CursorUtils.decode(cursor);

        LambdaQueryWrapper<Order> query = new LambdaQueryWrapper<Order>().eq(Order::getUserId, userId);
        if (statuses != null && !statuses.isEmpty()) {
            query.in(Order::getStatus, statuses);
        }
        if (c != null) {
            // 严格「早于」游标点；同一毫秒内靠 id 兜住顺序，避免重复或漏单
            query.and(w -> w
                    .lt(Order::getOrderTime, c.asTimestamp())
                    .or(w2 -> w2.eq(Order::getOrderTime, c.asTimestamp()).lt(Order::getId, c.getId())));
        }
        // 多取一条用来判断「还有没有下一页」，比额外 count(*) 便宜
        query.orderByDesc(Order::getOrderTime).orderByDesc(Order::getId)
                .last("LIMIT " + (pageSize + 1));

        List<Order> rows = orderMapper.selectList(query);
        boolean hasMore = rows.size() > pageSize;
        if (hasMore) {
            rows = rows.subList(0, pageSize);
        }
        String next = null;
        if (hasMore && !rows.isEmpty()) {
            Order last = rows.get(rows.size() - 1);
            next = CursorUtils.encode(
                    last.getOrderTime().atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(),
                    last.getId());
        }
        return new CursorPage<>(rows, next, hasMore);
    }

    /**
     * 顾客主动取消（只允许 1 待付款 → 6 已取消）。
     *
     * <p>已支付的单不在这里退：退款要落 payment_record 并反向结算，属于商家侧 2→7 的分支，
     * 顾客侧只给一句明确指引，别让前端猜。
     */
    public Order cancel(Long userId, Long orderId) {
        Order order = orderMapper.selectById(orderId);
        if (order == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "订单不存在");
        }
        if (!order.getUserId().equals(userId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无权操作该订单");
        }
        if (order.getStatus() == null || order.getStatus() != OrderStatus.PENDING_PAY) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "当前状态（" + OrderStatus.nameOf(order.getStatus()) + "）不可取消，已支付订单请联系商家退款");
        }
        // CAS：与超时任务、支付回调抢同一行，只有一方能成功
        if (orderMapper.cancelUnpaid(orderId, "顾客主动取消") != 1) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "订单状态已变化，请刷新后重试");
        }
        log.info("顾客取消订单 userId={} orderId={}", userId, orderId);
        return orderMapper.selectById(orderId);
    }

    public Map<String, Object> detail(Long userId, Long orderId) {
        Order order = orderMapper.selectById(orderId);
        if (order == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "订单不存在");
        }
        assertOwner(order, userId);
        List<OrderDetail> details = orderDetailMapper.selectList(
                new LambdaQueryWrapper<OrderDetail>().eq(OrderDetail::getOrderId, orderId));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("order", order);
        result.put("details", details);
        result.put("statusText", OrderStatus.nameOf(order.getStatus()));

        // 评价状态交给后端算：前端不该自己拼「已完成 && 未评价」这套规则
        boolean reviewable = order.getStatus() != null && order.getStatus() == OrderStatus.COMPLETED;
        List<Long> reviewed = reviewService.reviewedDishIds(orderId);
        boolean hasRatedDish = false;
        for (OrderDetail detail : details) {
            if (detail.getDishId() != null) {
                hasRatedDish = true;
                break;
            }
        }
        result.put("reviewable", reviewable && hasRatedDish && reviewed.isEmpty());
        result.put("reviewed", !reviewed.isEmpty());
        result.put("reviewedDishIds", reviewed);
        return result;
    }

    /**
     * 单品明细：价格取 dish.price，口味在这里做最后一道校验（购物车能被绕过）。
     */
    private OrderDetail buildDishDetail(OrderItemDTO item) {
        if (item.getDishId() == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "订单明细缺少菜品 id");
        }
        Dish dish = dishMapper.selectById(item.getDishId());
        if (dish == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "菜品不存在：id=" + item.getDishId());
        }
        if (dish.getStatus() == null || dish.getStatus() != 1) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "菜品「" + dish.getName() + "」已停售");
        }
        int number = item.getNumber() == null ? 1 : item.getNumber();

        OrderDetail detail = new OrderDetail();
        detail.setDishId(dish.getId());
        detail.setName(dish.getName());
        detail.setImage(dish.getImage());
        try {
            detail.setFlavor(flavorService.validate(dish.getId(), item.getFlavor()));
        } catch (BusinessException e) {
            // 口味校验用 PARAM_ERROR，这里补上菜名，前端能直接提示到具体某道菜
            throw new BusinessException(ErrorCode.PARAM_ERROR, "「" + dish.getName() + "」" + e.getMessage());
        }
        detail.setNumber(number);
        detail.setAmount(MoneyUtils.multiply(dish.getPrice(), number));
        return detail;
    }

    /**
     * 套餐明细：价格取 setmeal.price，<b>flavor 恒为 null</b>。
     *
     * <p>不展开成内含菜品：厨房小票要的是「一份双人套餐」，展开成 4 行会让小票与订单金额
     * 对不上（套餐价 ≠ 单品合计）。内含清单由商家端详情抽屉按 setmeal_dish 现查。
     */
    private OrderDetail buildSetmealDetail(OrderItemDTO item) {
        if (item.getDishId() != null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "一条明细不能同时是菜品和套餐");
        }
        Setmeal setmeal = setmealMapper.selectById(item.getSetmealId());
        if (setmeal == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "套餐不存在：id=" + item.getSetmealId());
        }
        if (setmeal.getStatus() == null || setmeal.getStatus() != 1) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "套餐「" + setmeal.getName() + "」已停售");
        }
        if (item.getFlavor() != null && !item.getFlavor().trim().isEmpty()) {
            // 套餐不带口味：顾客选了口味说明前端把套餐当成菜传了，静默丢掉会让小票少信息
            throw new BusinessException(ErrorCode.PARAM_ERROR,
                    "「" + setmeal.getName() + "」是套餐，不支持单独指定口味，请写在订单备注里");
        }
        int number = item.getNumber() == null ? 1 : item.getNumber();

        OrderDetail detail = new OrderDetail();
        detail.setSetmealId(setmeal.getId());
        detail.setName(setmeal.getName());
        detail.setImage(setmeal.getImage());
        detail.setFlavor(null);
        detail.setNumber(number);
        detail.setAmount(MoneyUtils.multiply(setmeal.getPrice(), number));
        return detail;
    }

    private Order findByIdempotencyKey(String key) {        if (key == null) {
            return null;
        }
        List<Order> list = orderMapper.selectList(
                new LambdaQueryWrapper<Order>().eq(Order::getIdempotencyKey, key));
        return list.isEmpty() ? null : list.get(0);
    }

    private void assertOwner(Order order, Long userId) {
        if (!order.getUserId().equals(userId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无权访问他人的订单");
        }
    }

    private String generateOrderNumber() {
        return "YS" + LocalDateTime.now().format(NUMBER_TS)
                + String.format("%04d", ThreadLocalRandom.current().nextInt(10000));
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
