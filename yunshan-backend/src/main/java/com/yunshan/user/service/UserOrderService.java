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
import org.springframework.beans.factory.ObjectProvider;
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

    /**
     * 订单号撞号后的最多重试次数。
     *
     * 订单号 = 秒级时间戳 + 4 位随机数，同一秒内只有 10000 种取值。
     * 并发场景下（CI 一秒钟能下 59 单）撞号不是小概率事件，必须有重试兜底。
     * 3 次重试后仍撞的概率 < (n/10000)^3，n 在百级时约 1e-6，足够。
     */
    private static final int NUMBER_RETRY = 3;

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

    /**
     * 优惠计算扩展点（券、积分等）。
     *
     * <p>Spring 会把所有 OrderDiscountProvider 实现收集进来；
     * 一个都没有时是空列表，下单流程照常走（只是没优惠）——
     * 这样某个模块没启用不会导致整个下单不可用。
     */
    private final List<OrderDiscountProvider> discountProviders;

    /**
     * 库存扩展点（W14）。
     *
     * <p>用 Optional 包一层而不是直接注入：库存模块是本项目的可选件
     * （纯点餐、不设库存的部署不需要它）。没有实现时降级为「不占库存」，
     * 而不是启动失败 —— 与 discountProviders 用 List 注入是同一个理由。
     */
    /**
     * 库存扩展点（延迟解析）。
     *
     * <p><b>为什么不在构造函数里 getIfAvailable()</b>：那样会拿到 null。
     * 原因是被依赖的 OrderStockProviderImpl 自己也依赖 DishStockService，
     * 而 DishStockService 又依赖若干 mapper —— 构造函数执行时整个链路
     * 可能还没就绪。保存 ObjectProvider 引用、用时再取，
     * 让 Spring 在真正需要时才解析，就没有这个时序问题。
     */
    private final ObjectProvider<OrderStockProvider> stockProviderRef;

    /** 「库存扩展点未注册」只打一次日志，避免每单刷屏。 */
    private final java.util.concurrent.atomic.AtomicBoolean stockMissingLogged
            = new java.util.concurrent.atomic.AtomicBoolean(false);

    public UserOrderService(OrderMapper orderMapper, OrderDetailMapper orderDetailMapper,
                            AddressService addressService, DishMapper dishMapper, SetmealMapper setmealMapper,
                            FlavorService flavorService,
                            CartService cartService, PaymentRecordService paymentRecordService,
                            MockPayComponent mockPayComponent, ShopConfigService shopConfigService,
                            OrderNotifier orderNotifier, ReviewService reviewService,
                            List<OrderDiscountProvider> discountProviders,
                            ObjectProvider<OrderStockProvider> stockProviderProvider) {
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
        // 按 order() 升序：券(10) 先于积分(20)，让积分按券后金额算
        this.stockProviderRef = stockProviderProvider;
        List<OrderDiscountProvider> sorted = new ArrayList<>(discountProviders);
        sorted.sort(java.util.Comparator.comparingInt(OrderDiscountProvider::order));
        this.discountProviders = sorted;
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

        // ---------- 优惠计算（W12）----------
        // 顺序：先券后积分（各 provider 自己声明 order()，这里排序保证）。
        // 券先算是因为积分抵扣按「券后金额」算，这样用户能少花积分。
        DiscountApplyResult discount = applyDiscounts(userId, total, details, dto);

        BigDecimal payable = total
                .subtract(discount.getCouponAmount())
                .subtract(discount.getPointsDeduct());
        if (payable.compareTo(MoneyUtils.zero()) < 0) {
            payable = MoneyUtils.zero();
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
        // 优惠分列存：对账要能分别看到券让了多少、积分抵了多少
        order.setCouponId(discount.getCouponId());
        order.setCouponAmount(discount.getCouponAmount());
        order.setPointsUsed(discount.getPointsUsed());
        order.setPointsDeduct(discount.getPointsDeduct());
        order.setPickupType(dto.getPickupType() == null ? 2 : dto.getPickupType());
        order.setReserveTime(trimToNull(dto.getReserveTime()));
        order.setRemark(dto.getRemark());
        order.setPayMethod(dto.getPayMethod());
        order.setOrderTime(LocalDateTime.now());
        order.setIdempotencyKey(idemKey);

        InsertResult inserted = insertOrderWithNumberRetry(order, idemKey, userId);
        if (inserted.idempotentHit) {
            // 幂等命中：原单已经存在（含明细），不重复插明细、不清购物车
            Order existing = inserted.order;
            return new OrderSubmitVO(existing.getId(), existing.getNumber(),
                    existing.getAmount(), existing.getStatus(), true);
        }

        for (OrderDetail detail : details) {
            detail.setOrderId(order.getId());
            orderDetailMapper.insert(detail);
        }

        // ---------- 占库存（W14）----------
        // 放在事务内、明细落库之后：占用失败就整单回滚，
        // 不留下「点了提交但没货」的待付款订单占着购物车。
        // 用 OrderLine 传原始明细（含套餐），套餐展开交给库存模块 —— 它才读得到 setmeal_dish。
        occupyStock(order.getId(), details);

        if (Boolean.TRUE.equals(dto.getClearCart())) {
            cartService.clear(userId);
        }

        // 优惠核销放在事务提交之后：避免「券锁了但订单回滚」造成券白废。
        // 极端情况下（提交后进程挂掉）可能券没锁，这比「订单没成但券没了」对用户友好。
        final Long orderId = order.getId();
        final DiscountApplyResult applied = discount;
        // total 在上面被重新赋值过（逐项累加），不是 effectively final，
        // lambda 里用不了。拷一份 final 副本 —— 语义上也更对：
        // 这里要的是「落库时的原价」，不是之后可能变的那个变量。
        final BigDecimal bookedOriginal = total;
        registerAfterCommit(() -> applyDiscountEffects(orderId, bookedOriginal, applied));

        log.info("下单成功 orderId={} number={} amount={} payable={} coupon={} points={} items={}",
                order.getId(), order.getNumber(), total, payable,
                discount.getCouponAmount(), discount.getPointsDeduct(), details.size());
        return OrderSubmitVO.withDiscount(order.getId(), order.getNumber(), total,
                discount.getCouponAmount(), discount.getPointsDeduct(), discount.getPointsUsed(),
                discount.getSummary(), order.getStatus(), false);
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
                releaseStock(orderId);   // 超时关闭也要还库存（W14）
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
            // 并发重复支付：唯一索引挡住了第二条流水。
            //
            // 这里必须重试几次再判定失败，原因是事务可见性：
            // 撞索引说明「另一笔支付正在写」，但那一刻它可能<还没提交>，
            // 所以立即回读会读不到（RR 隔离下更明显）—— 直接把这种时序
            // 当成「支付失败」是错的，用户会看到「失败」但其实第一次已成功。
            //
            // 重试 3 次、每次 40ms：正常提交在毫秒级完成，3 次足够覆盖；
            // 真读不到才是异常情况。
            PaymentRecord paid = null;
            for (int attempt = 0; attempt < 3 && paid == null; attempt++) {
                paid = paymentRecordService.findByOrderId(orderId);
                if (paid == null) {
                    try {
                        Thread.sleep(40L);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
            if (paid != null) {
                return new PayVO(orderId, order.getNumber(), paid.getPayNo(), paid.getTradeNo(),
                        paid.getAmount(), OrderStatus.PENDING_ACCEPT, true);
            }
            // 回读仍为空：说明订单本身已经不在「可支付」状态（超时取消等），
            // 给出比「请重试」更能指导用户的话术
            log.warn("支付撞唯一索引但回读不到流水 orderId={} 当前状态={}",
                    orderId, orderMapper.selectById(orderId) == null ? "已删除" : "见状态");
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "这笔订单正在被处理（可能已支付成功），请刷新订单页确认，不要重复支付");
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

        // 纯 id 游标：不依赖时间精度与时区（理由见 OrderMapper.selectByCursor 注释）
        List<Order> rows = orderMapper.selectByCursor(
                userId, statuses,
                c == null ? null : c.getId(),
                pageSize + 1);

        boolean hasMore = rows.size() > pageSize;
        if (hasMore) {
            rows = new ArrayList<>(rows.subList(0, pageSize));
        }
        String next = null;
        if (hasMore && !rows.isEmpty()) {
            next = CursorUtils.encode(rows.get(rows.size() - 1).getId());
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
        // 取消成功后把库存还回去（W14）。放在 CAS 之后：
        // 只有真正取消了才还，重复取消不会重复还
        releaseStock(orderId);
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

    /**
     * 插入订单，撞号自动换号重试。
     *
     * <p>为什么必须区分冲突来源：{@code orders} 上有两个唯一索引 ——
     * {@code uk_orders_number}（订单号）和 {@code uk_orders_idem}（幂等键）。
     * 原来的写法 catch 到 DuplicateKeyException 就去按幂等键回读，
     * 但「订单号撞了」时幂等键是新的，回读必然为空，于是把撞号
     * 误报成「订单提交失败，请重试」——真实原因被永久藏起来了。
     *
     * <p>具体表现：CI 一秒钟跑出 59 单，4 位随机数必然撞；
     * 本地跑得慢，一秒几单，所以这个 bug 只在 CI 出现。
     *
     * <p>修法：先判断是不是幂等键冲突（回读命中就返回已有订单），
     * 否则认定是订单号撞了，换号重试，最多 {@link #NUMBER_RETRY} 次。
     *
     * @return 已落库的订单；若是重复提交则返回原单（affected=false 的语义由调用方处理）
     */
    private InsertResult insertOrderWithNumberRetry(Order order, String idemKey, Long userId) {
        for (int attempt = 0; attempt <= NUMBER_RETRY; attempt++) {
            try {
                orderMapper.insert(order);
                return new InsertResult(order, false);
            } catch (DuplicateKeyException e) {
                // 先按幂等键回读：命中的话这是重复提交，直接返回原单
                Order existing = findByIdempotencyKey(idemKey);
                if (existing != null) {
                    assertOwner(existing, userId);
                    return new InsertResult(existing, true);
                }

                // 不是幂等冲突 → 订单号撞了，换一个再试
                if (attempt < NUMBER_RETRY) {
                    String retryNumber = generateOrderNumber();
                    log.warn("订单号撞号 number={} 第 {} 次重试，换号 {}",
                            order.getNumber(), attempt + 1, retryNumber);
                    order.setNumber(retryNumber);
                    continue;
                }
                log.error("订单号连续 {} 次撞号，放弃。number={}", NUMBER_RETRY, order.getNumber());
                throw new BusinessException(ErrorCode.BUSINESS_ERROR, "订单提交失败，请重试");
            }
        }
        // 循环必然在上面 return 或 throw，这里只为编译器
        throw new BusinessException(ErrorCode.BUSINESS_ERROR, "订单提交失败，请重试");
    }

    /** 插入结果：订单本体 + 是否命中幂等（命中时不重复插明细、不清购物车）。 */
    private static final class InsertResult {
        final Order order;
        final boolean idempotentHit;

        InsertResult(Order order, boolean idempotentHit) {
            this.order = order;
            this.idempotentHit = idempotentHit;
        }
    }

    // ==================================================================
    // 优惠计算（W12）
    // ==================================================================

    /**
     * 依次询问各优惠扩展点能抵多少，汇总成一个结果。
     *
     * <p><b>关键：一个 provider 不可用不影响其他 provider，更不影响下单。</b>
     * 用户选了张过期券，不该整单失败——把券退回「不使用」，
     * 订单照常下，前端提示「券已过期」即可。
     * 所以这里 catch 所有异常，只记日志。
     *
     * @param originalAmount 明细合计（原价）
     */
    private DiscountApplyResult applyDiscounts(Long userId,
                                               BigDecimal originalAmount,
                                               List<OrderDetail> details,
                                               OrderSubmitDTO dto) {
        DiscountApplyResult result = DiscountApplyResult.empty();
        if (discountProviders == null || discountProviders.isEmpty()) {
            return result;
        }

        // 收集上下文：券的适用范围判断需要分类与菜品 id
        List<Long> dishIds = new ArrayList<>();
        List<Long> setmealIds = new ArrayList<>();
        List<Long> categoryIds = new ArrayList<>();
        for (OrderDetail detail : details) {
            if (detail.getDishId() != null) {
                dishIds.add(detail.getDishId());
                Dish dish = dishMapper.selectById(detail.getDishId());
                if (dish != null && dish.getCategoryId() != null) {
                    categoryIds.add(dish.getCategoryId());
                }
            }
            if (detail.getSetmealId() != null) {
                setmealIds.add(detail.getSetmealId());
                Setmeal setmeal = setmealMapper.selectById(detail.getSetmealId());
                if (setmeal != null && setmeal.getCategoryId() != null) {
                    categoryIds.add(setmeal.getCategoryId());
                }
            }
        }

        OrderDiscountProvider.DiscountRequest request = new OrderDiscountProvider.DiscountRequest(
                userId, originalAmount, dto.getCouponId(), dto.getPointsUsed(),
                categoryIds, dishIds, setmealIds);

        // 逐个问。注意点是：后一个 provider 拿到的 originalAmount 仍是「原价」，
        // 而不是「上一个减完的余额」——各 provider 自己算自己的，
        // 汇总时统一扣减，这样谁会抵多少是可预测的、可测试的。
        for (OrderDiscountProvider provider : discountProviders) {
            try {
                OrderDiscountProvider.DiscountResult r = provider.calculate(request);
                if (r == null || !r.isApplicable()
                        || r.getAmount().compareTo(MoneyUtils.zero()) <= 0) {
                    if (r != null && r.getReason() != null) {
                        log.debug("优惠未使用 provider={} reason={}", provider.providerName(), r.getReason());
                    }
                    continue;
                }
                if ("coupon".equals(r.getKind())) {
                    result.addCoupon(r.getAmount(), r.getCouponId(), r.getReason());
                } else if ("points".equals(r.getKind())) {
                    result.addPoints(r.getAmount(), r.getPointsConsumed(), r.getReason());
                } else {
                    log.warn("未知的优惠类型 provider={} kind={}", provider.providerName(), r.getKind());
                }
            } catch (Exception e) {
                // 优惠算错不该拖垮下单：记日志，跳过这个 provider
                log.warn("优惠计算异常，已跳过 provider={}", provider.providerName(), e);
            }
        }

        // 兜底：优惠总额不能超过原价（否则实付为负，会变成「商家倒贴」）
        BigDecimal cap = originalAmount;
        if (result.totalDiscount().compareTo(cap) > 0) {
            log.warn("优惠总额 {} 超过订单原价 {}，按原价封顶", result.totalDiscount(), cap);
            return capDiscount(result, cap);
        }
        return result;
    }

    /**
     * 优惠总额超上限时按比例缩减。
     *
     * <p>顺序上先缩积分：积分是用户自己的资产，少用一点还能留着下次用；
     * 券是一次性的，缩了就是真损失。所以优先保住券的额度。
     */
    private DiscountApplyResult capDiscount(DiscountApplyResult raw, BigDecimal cap) {
        DiscountApplyResult capped = DiscountApplyResult.empty();
        BigDecimal coupon = raw.getCouponAmount();
        BigDecimal points = raw.getPointsDeduct();

        if (coupon.compareTo(cap) >= 0) {
            // 券就够覆盖全部：积分不用了
            capped.addCoupon(cap, raw.getCouponId(), "券已覆盖全部金额");
            return capped;
        }
        capped.addCoupon(coupon, raw.getCouponId(), "已使用优惠券");
        BigDecimal remain = cap.subtract(coupon);
        if (points.compareTo(remain) > 0) {
            // 积分按比例缩：抵多少金额，就只用对应比例的积分
            int used = raw.getPointsUsed() == null ? 0 : raw.getPointsUsed();
            int scaled = remain.compareTo(BigDecimal.ZERO) <= 0 ? 0
                    : (int) Math.floor(used * remain.doubleValue() / points.doubleValue());
            capped.addPoints(remain, scaled, "积分抵扣（已按订单金额封顶）");
        } else {
            capped.addPoints(points, raw.getPointsUsed(), "已使用积分");
        }
        return capped;
    }

    /**
     * 事务提交后依次通知各 provider 做核销。
     *
     * <p>每个 provider 只拿到「它自己该抵多少」，而不是全部优惠汇总：
     * 券 provider 不该管积分抵了多少，反之亦然。职责单一，
     * 也让幂等实现更容易（各自只认自己那一类记录）。
     */
    /**
     * 按订单明细占库存（W14）。
     *
     * <p><b>为什么失败要抛异常</b>：下单是同步动作，顾客还在页面上等着。
     * 库存不够就明确告诉他「宫保鸡丁今日仅剩 3 份」，让他改数量重下 ——
     * 这比「下单成功然后商家打电话说没货」好得多。
     *
     * <p>库存模块没有部署时（stockProvider == null）直接跳过：
     * 纯点餐场景不需要限量，不该因为缺这个组件就下不了单。
     */
    /**
     * 取库存扩展点。没有实现（纯点餐部署）时返回 null，调用方跳过。
     *
     * <p>每次调用都 getIfAvailable 而不是缓存：这个 Bean 是无状态的，
     * 多一次哈希查找换来「不会因为时序问题拿到 null」，值得。
     */
    private OrderStockProvider stockProvider() {
        return stockProviderRef == null ? null : stockProviderRef.getIfAvailable();
    }

    private void occupyStock(Long orderId, List<OrderDetail> details) {
        // 诊断日志：W14 接线期排查用。provider 为 null 说明库存模块没找到，
        // 此时静默跳过会让「限量」形同虚设，所以必须能看见。
        OrderStockProvider provider = stockProvider();
        if (provider == null) {
            if (stockMissingLogged.compareAndSet(false, true)) {
                log.warn("库存扩展点未注册，限量功能不生效（纯点餐部署可忽略）");
            }
            return;
        }
        List<OrderStockProvider.OrderLine> lines = toStockLines(details);
        if (lines.isEmpty()) {
            return;
        }
        OrderStockProvider.StockOccupyResult result = provider.occupy(orderId, lines);
        if (!result.isOk()) {
            // 直接透传库存模块的文案：它知道是「已沽清」还是「只剩 3 份」
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, result.getMessage());
        }
    }

    /**
     * 释放订单占用的库存（W14）。取消、超时关闭、退款三处都要调。
     *
     * <p><b>为什么不抛异常</b>：这是取消链路的一环，库存回滚失败
     * 不该让顾客取消不了订单。实现方内部已经兜住了失败。
     */
    public void releaseStock(Long orderId) {
        if (stockProviderRef == null || orderId == null) {
            return;
        }
        List<OrderDetail> details = orderDetailMapper.selectList(
                new LambdaQueryWrapper<OrderDetail>().eq(OrderDetail::getOrderId, orderId));
        List<OrderStockProvider.OrderLine> lines = toStockLines(details);
        if (lines.isEmpty()) {
            return;
        }
        stockProvider().release(orderId, lines);
    }

    /**
     * 明细 → 库存接口的行。
     *
     * <p>套餐与菜品二选一，按 {@code setmealId}/{@code dishId} 哪个非空判断。
     * 两者都空的行（理论不该出现）静默跳过：宁可少扣库存，也不要因为一条
     * 脏明细让整单下不了。
     */
    private List<OrderStockProvider.OrderLine> toStockLines(List<OrderDetail> details) {
        List<OrderStockProvider.OrderLine> lines = new ArrayList<>();
        if (stockProvider() == null || details == null) {
            return lines;
        }
        for (OrderDetail detail : details) {
            Integer number = detail.getNumber() == null ? 1 : detail.getNumber();
            if (detail.getSetmealId() != null) {
                lines.add(OrderStockProvider.OrderLine.setmeal(detail.getSetmealId(), number));
            } else if (detail.getDishId() != null) {
                lines.add(OrderStockProvider.OrderLine.dish(detail.getDishId(), number));
            }
        }
        return lines;
    }


    private void applyDiscountEffects(Long orderId, BigDecimal originalAmount,
                                      DiscountApplyResult result) {
        if (discountProviders == null || discountProviders.isEmpty()) {
            return;
        }
        if (result.totalDiscount().compareTo(MoneyUtils.zero()) <= 0) {
            return;
        }
        for (OrderDiscountProvider provider : discountProviders) {
            BigDecimal own = providerAmount(provider, result);
            if (own.compareTo(MoneyUtils.zero()) <= 0) {
                continue;
            }
            try {
                provider.onOrderCreated(orderId, originalAmount, own);
            } catch (Exception e) {
                // 核销失败要记 error：这是真金白银的不一致，需要人工介入
                log.error("优惠核销失败 orderId={} provider={} amount={}",
                        orderId, provider.providerName(), own, e);
            }
        }
    }

    /**
     * 判断某个 provider 对应的是「券」还是「积分」，取出它该抵的金额。
     *
     * <p>用类名/包名判断是权宜之计。更干净的做法是让 provider 暴露一个
     * {@code kind()} 方法，但那要给接口加方法、所有实现跟着改。
     * 当前只有券和积分两类，用 kindOf() 保持接口稳定。
     */
    private BigDecimal providerAmount(OrderDiscountProvider provider, DiscountApplyResult result) {
        String name = provider.providerName().toLowerCase();
        String pkg = provider.getClass().getPackage() == null ? ""
                : provider.getClass().getPackage().getName().toLowerCase();
        boolean isPoints = name.contains("points") || pkg.contains("member");
        return isPoints ? result.getPointsDeduct() : result.getCouponAmount();
    }

    /**
     * 订单退款时回退优惠。
     *
     * <p>public 是给退款流程调的。幂等由各 provider 自己保证。
     */
    public void refundDiscounts(Long orderId) {
        if (discountProviders == null || discountProviders.isEmpty()) {
            return;
        }
        for (OrderDiscountProvider provider : discountProviders) {
            try {
                provider.onOrderRefunded(orderId);
            } catch (Exception e) {
                log.error("优惠回退失败 orderId={} provider={}", orderId, provider.providerName(), e);
            }
        }
    }

    /**
     * 注册「事务提交后」回调。
     *
     * <p>没有活动事务时（比如测试直接调 Service）立即执行，
     * 否则测试里永远等不到核销。
     */
    private void registerAfterCommit(Runnable action) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            action.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                action.run();
            }
        });
    }

    private String generateOrderNumber() {
        // 秒级时间戳 + 6 位随机数：同秒 100 万种取值，比原来的 1 万种安全两个数量级。
        // 注意：这不是唯一性保证（唯一性靠 uk_orders_number + 上面的重试），
        // 只是把碰撞概率压到重试几乎不会触发的程度。
        return "YS" + LocalDateTime.now().format(NUMBER_TS)
                + String.format("%06d", ThreadLocalRandom.current().nextInt(1000000));
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
