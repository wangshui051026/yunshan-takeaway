package com.yunshan.delivery.service;

import com.yunshan.common.constant.OrderStatus;
import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.delivery.dto.LocationReportDTO;
import com.yunshan.delivery.entity.DeliveryTask;
import com.yunshan.delivery.entity.Rider;
import com.yunshan.delivery.entity.RiderLocation;
import com.yunshan.delivery.mapper.DeliveryTaskMapper;
import com.yunshan.delivery.mapper.RiderLocationMapper;
import com.yunshan.delivery.mapper.RiderMapper;
import com.yunshan.delivery.vo.DeliveryOverviewVO;
import com.yunshan.delivery.vo.DeliveryTaskVO;
import com.yunshan.delivery.vo.DeliveryTrackVO;
import com.yunshan.delivery.vo.RiderRankVO;
import com.yunshan.user.entity.Order;
import com.yunshan.user.mapper.OrderMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 配送核心：任务创建、派单（自动 / 手动）、取货、送达、取消、轨迹、总览。
 *
 * <p><b>一、任务与订单的关系</b><br>
 * 一张订单最多一个配送任务（{@code uk_delivery_order}）。任务状态与订单状态
 * 是两条独立的状态机，但在同一时刻必须自洽：
 * <pre>
 *   任务 2 已派    ↔ 订单 3 已接单
 *   任务 3 已取货  ↔ 订单 4 派送中
 *   任务 4 已送达  ↔ 订单 5 已完成
 * </pre>
 * 这里的做法是：<b>先动任务，再动订单</b>。任务那步用 CAS，抢不到立刻返回，
 * 订单根本不会被碰；抢到了才推订单状态。反过来先推订单的话，
 * 任务派单失败时订单已经变成「已接单」，前端就会看到一张没人送的已接单订单。
 *
 * <p><b>二、为什么派单必须在一个事务里，且在手数用原子 SQL</b><br>
 * 派单要同时改两处：任务的 rider_id/status 和骑手的 current_orders。
 * 这两处必须一起成功，否则：
 * <ul>
 *   <li>任务改了、骑手没加 → 系统以为他很闲，继续往他身上压单，直到真的堆爆；</li>
 *   <li>骑手加了、任务没改 → 他被永久占用一格运力，且没有任何单可送。</li>
 * </ul>
 * 而且「挑最闲的人」和「给他加一单」之间有窗口：两个人同时派单会挑到同一个骑手。
 * 所以先 {@code selectAvailable}（按在手数升序）、拿到候选后再用
 * {@code increaseLoadIfNotFull} 做<b>带条件的原子 +1</b>：
 * 影响 0 行说明他在这几毫秒里被填满了，换下一个候选继续试。
 * 这比「先查 current_orders 再判断 < 5」可靠，因为判满和加一并发在同一条语句里。
 *
 * <p><b>三、平均配送时长的口径</b><br>
 * {@code AVG(arrive_time − assign_time)}，单位分钟，只统计已送达任务。
 * 用「派单→送达」而不是「下单→送达」：后者包含商家做饭时间，
 * 拿去考核骑手不公平，拿去分析运营又太笼统。口径只有这一处，见
 * {@code DeliveryTaskMapper.avgDeliveryMinutes}。
 */
@Service
public class DeliveryService {

    private static final Logger log = LoggerFactory.getLogger(DeliveryService.class);

    /** 待派单列表一次最多取多少条：商家页面上没人会翻到第 200 条，取太多只是拖慢首屏。 */
    private static final int PENDING_LIMIT = 100;

    /** 后台「全部任务」一次最多取多少条。 */
    private static final int ALL_TASKS_LIMIT = 200;

    /**
     * 店铺坐标（起点）。
     *
     * <p>真实项目应当从 {@code shop_config} 读，但这个项目的配置表里没有经纬度项，
     * 而 {@code MockLocationComponent} 里已经有一份固定的门店坐标。
     * 为了不与「零真实第三方」的红线冲突（不引入地图服务、不做地理编码），
     * 这里用同一组常量：门店 = 深圳科技园。
     * 换门店时两处要一起改，所以注释写明来源。
     */
    private static final BigDecimal SHOP_LAT = new BigDecimal("22.540501");
    private static final BigDecimal SHOP_LNG = new BigDecimal("113.934457");

    /**
     * 收货地址的估算偏移（纬度 / 经度各 −0.006 度，约 650 米）。
     *
     * <p>收货地址表只有「省市区 + 详细地址」，没有经纬度列，也没有做地理编码。
     * 轨迹页需要一个终点才能把线画完整，所以用门店坐标做固定偏移推导一个点，
     * 并在 VO 里用 {@code endApproximate = true} 明确标注这是估算值 ——
     * 不能让前端或顾客误以为这是精确的收货坐标。
     */
    private static final BigDecimal END_LAT_OFFSET = new BigDecimal("-0.0060000");
    private static final BigDecimal END_LNG_OFFSET = new BigDecimal("-0.0060000");

    private final DeliveryTaskMapper deliveryTaskMapper;
    private final RiderMapper riderMapper;
    private final RiderLocationMapper riderLocationMapper;
    private final OrderMapper orderMapper;
    private final RiderService riderService;

    public DeliveryService(DeliveryTaskMapper deliveryTaskMapper, RiderMapper riderMapper,
                           RiderLocationMapper riderLocationMapper, OrderMapper orderMapper,
                           RiderService riderService) {
        this.deliveryTaskMapper = deliveryTaskMapper;
        this.riderMapper = riderMapper;
        this.riderLocationMapper = riderLocationMapper;
        this.orderMapper = orderMapper;
        this.riderService = riderService;
    }

    // ==================================================================
    // 一、任务创建
    // ==================================================================

    /**
     * 订单支付后创建配送任务（status=1 待派）。
     *
     * <p><b>幂等靠唯一索引，不靠先查后插</b>（铁律第三条）：直接 insert，
     * 撞 {@code uk_delivery_order} 就说明这单已经有任务了，回读返回原任务。
     * 先 select 再 insert 在并发下有窗口 —— 支付回调重试、前端连点两下都会撞上。
     *
     * <p><b>为什么要校验订单状态</b>：只有「已支付」的订单才需要配送。
     * 待付款（1）的单还没给钱，创建任务等于提前占运力；
     * 已取消（6）/已退款（7）的单更不该派。允许的状态是 2/3/4
     * （待接单、已接单、派送中）—— 后两个是为「补建任务」留的口子：
     * 商家先接了单、甚至已经手动标成派送中，配送任务才补建，这在运营中真实存在。
     *
     * <p>非配送单（到店自取）不创建任务：{@code pickup_type = 1} 时顾客自己来拿，
     * 建了任务也没人送，还会一直挂在待派列表里。
     *
     * @return 新建或已存在的任务
     */
    @Transactional(rollbackFor = Exception.class)
    public DeliveryTask createTask(Long orderId) {
        if (orderId == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "订单 id 不能为空");
        }
        Order order = orderMapper.selectById(orderId);
        if (order == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "订单不存在，无法创建配送任务");
        }
        if (order.getStatus() == null || order.getStatus() < OrderStatus.PENDING_ACCEPT
                || order.getStatus() > OrderStatus.DELIVERING) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "订单 " + order.getNumber() + " 当前是「" + OrderStatus.nameOf(order.getStatus())
                            + "」，只有已支付待配送的订单才需要建配送任务");
        }

        DeliveryTask exists = deliveryTaskMapper.selectByOrderId(orderId);
        if (exists != null) {
            return exists;
        }

        DeliveryTask task = new DeliveryTask();
        task.setOrderId(orderId);
        task.setRiderId(null);
        task.setStatus(DeliveryTask.STATUS_PENDING);
        task.setDistanceKm(estimateDistanceKm());
        try {
            deliveryTaskMapper.insert(task);
        } catch (DuplicateKeyException e) {
            // 并发下另一个线程刚插进去：唯一索引挡住了，回读返回那一行
            log.info("配送任务已存在，返回原任务 orderId={}", orderId);
            DeliveryTask existing = deliveryTaskMapper.selectByOrderId(orderId);
            if (existing == null) {
                throw new BusinessException(ErrorCode.SERVER_ERROR,
                        "创建配送任务失败，请稍后重试");
            }
            return existing;
        }
        log.info("创建配送任务 orderId={} orderNumber={} taskId={}", orderId, order.getNumber(), task.getId());
        return task;
    }

    // ==================================================================
    // 二、派单
    // ==================================================================

    /**
     * 自动派单：挑「在线且在手单数最少」的骑手。
     *
     * <p>执行顺序刻意如此，每一步都在缩小并发窗口：
     * <ol>
     *   <li>{@code selectAvailable} 按 {@code current_orders ASC, id ASC} 取候选，
     *       最闲的排在第一个；</li>
     *   <li>对候选依次调 {@code increaseLoadIfNotFull} 做<b>带容量条件的原子 +1</b>，
     *       第一个返回 1 的就是抢到的骑手；</li>
     *   <li>用 CAS {@code assign} 把任务从 1 推到 2。<b>这一步失败要回滚</b>——
     *       说明这单已经被别人派走了，刚才给骑手加的 1 是白加的，必须退回去；</li>
     *   <li>订单状态 3→4 由调用方（商家接单流程）推进，本方法只负责任务与骑手。</li>
     * </ol>
     *
     * <p>为什么不是「先 assign 任务再 increaseLoad」：任务 CAS 成功后如果所有骑手
     * 都满了，任务就卡在「已派单但没有骑手」的非法状态。反过来先占骑手，
     * 最坏情况是「骑手多占一格但任务没派成」，这个状态是安全的（可以退回），
     * 而且这里当场就退了。
     *
     * @return 派单后的任务视图
     * @throws BusinessException 没有可接单骑手，或这单已被派走
     */
    @Transactional(rollbackFor = Exception.class)
    public DeliveryTaskVO autoAssign(Long orderId) {
        DeliveryTask task = requireTask(orderId);
        if (task.getStatus() != DeliveryTask.STATUS_PENDING) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "订单 " + orderNumberOf(orderId) + " 的配送任务已经是「"
                            + DeliveryTask.nameOf(task.getStatus()) + "」，不需要再派单");
        }

        List<Rider> candidates = riderMapper.selectAvailable(Rider.MAX_LOAD);
        if (candidates.isEmpty()) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "现在没有空闲骑手（在线且手上不足 " + Rider.MAX_LOAD + " 单），"
                            + "请稍后再试，或先给骑手上线，或改为手动指定一位骑手");
        }

        Long assignedRiderId = null;
        for (Rider candidate : candidates) {
            // 带容量条件的原子 +1：0 行说明他在挑选之后被填满了，换下一个
            if (riderMapper.increaseLoadIfNotFull(candidate.getId(), Rider.MAX_LOAD) == 1) {
                assignedRiderId = candidate.getId();
                break;
            }
        }
        if (assignedRiderId == null) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "候选骑手在这几秒内都被派满了，请重试；如果反复出现，说明该加人了");
        }

        if (deliveryTaskMapper.assign(orderId, assignedRiderId) != 1) {
            // 任务已被别人抢走：把刚占用的那一格运力退回去，再如实报错
            riderMapper.decreaseLoad(assignedRiderId);
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "订单 " + orderNumberOf(orderId) + " 刚被其他人派走了，请刷新列表后重试");
        }

        completeAssignSideEffects(assignedRiderId);
        log.info("自动派单 orderId={} → riderId={} (候选 {} 人)", orderId, assignedRiderId, candidates.size());
        return detail(orderId);
    }

    /**
     * 手动派单：商家指定骑手。
     *
     * <p>与自动派单共用同一套落地顺序（先占骑手运力、再 CAS 任务），区别只在
     * 「人是谁」由商家决定，因此要额外校验这个人现在<b>能不能</b>接：
     * 不在线、或已满 5 单，都直接拒绝并说清原因 —— 商家点错了要立刻知道，
     * 而不是等派完之后在列表里发现「骑手：空」。
     *
     * <p>为什么满单的拒绝信息要带上「先送完再派」：操作人看到的是一句拒绝，
     * 心里想的是「那我该怎么办」。告诉他下一步，比只说「不行」有用。
     */
    @Transactional(rollbackFor = Exception.class)
    public DeliveryTaskVO manualAssign(Long orderId, Long riderId) {
        DeliveryTask task = requireTask(orderId);
        if (task.getStatus() != DeliveryTask.STATUS_PENDING) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "订单 " + orderNumberOf(orderId) + " 的配送任务已经是「"
                            + DeliveryTask.nameOf(task.getStatus()) + "」，不需要再派单");
        }
        Rider rider = riderId == null ? null : riderMapper.selectById(riderId);
        if (rider == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "骑手不存在或已删除，请刷新后重选");
        }
        int holding = rider.getCurrentOrders() == null ? 0 : rider.getCurrentOrders();
        if (!Rider.isOnline(rider.getStatus())) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "骑手「" + rider.getName() + "」当前是离线状态，先让他上线再派单");
        }
        if (holding >= Rider.MAX_LOAD) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "骑手「" + rider.getName() + "」手上已经 " + holding + " 单（上限 "
                            + Rider.MAX_LOAD + " 单），先送完再派；急的话换一位骑手");
        }

        // 原子 +1（带容量守卫）：即使读到这里之后他被别人填满，也不会超派
        if (riderMapper.increaseLoadIfNotFull(riderId, Rider.MAX_LOAD) != 1) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "骑手「" + rider.getName() + "」刚被派了单，现在已满 " + Rider.MAX_LOAD
                            + " 单，请换一位骑手");
        }
        if (deliveryTaskMapper.assign(orderId, riderId) != 1) {
            riderMapper.decreaseLoad(riderId);
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "订单 " + orderNumberOf(orderId) + " 刚被其他人派走了，请刷新列表后重试");
        }

        completeAssignSideEffects(riderId);
        log.info("手动派单 orderId={} → riderId={} name={}", orderId, riderId, rider.getName());
        return detail(orderId);
    }

    /**
     * 派单成功后的连带动作：骑手状态从「空闲」变「配送中」。
     *
     * <p>只在原本是空闲时改：他可能已经在配送中（手上有别的单），
     * 这时再写一次 2 是无意义的更新，还会多一条 binlog。
     * 状态改动不是关键路径（漏改最多是显示上不够准，运力判定看的是 current_orders），
     * 所以放在任务 CAS 成功之后。
     */
    private void completeAssignSideEffects(Long riderId) {
        Rider rider = riderMapper.selectById(riderId);
        if (rider != null && rider.getStatus() != null && rider.getStatus() == Rider.STATUS_IDLE) {
            riderMapper.updateStatus(riderId, Rider.STATUS_DELIVERING);
        }
    }

    // ==================================================================
    // 三、取货 / 送达 / 取消
    // ==================================================================

    /**
     * 骑手取货：任务 2 已派 → 3 已取货，订单 3 已接单 → 4 派送中。
     *
     * <p>两步都走条件更新。任务 CAS 失败就是「这单还没派」或「已经取过了」，
     * 两种都要说清是哪一种 —— 操作人需要知道该去派单还是该去送达。
     */
    @Transactional(rollbackFor = Exception.class)
    public DeliveryTaskVO pickup(Long orderId) {
        DeliveryTask task = requireTask(orderId);
        if (task.getStatus() == DeliveryTask.STATUS_PENDING) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "订单 " + orderNumberOf(orderId) + " 还没派给骑手，先派单再取货");
        }
        if (task.getStatus() == DeliveryTask.STATUS_PICKED) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "订单 " + orderNumberOf(orderId) + " 已经取过货了，直接点送达即可");
        }
        if (deliveryTaskMapper.pickup(orderId) != 1) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "订单 " + orderNumberOf(orderId) + " 的配送状态刚发生变化，请刷新后重试");
        }
        // 订单侧同步推进到「派送中」。任务已经 CAS 成功，这里失败的概率极低；
        // 若订单已被退款（7），说明商家在骑手取货的同一瞬间退了款，不该再往前推。
        int rows = orderMapper.deliver(orderId);
        if (rows != 1) {
            log.warn("取货后订单状态未推进（可能已退款）orderId={}", orderId);
        }
        log.info("骑手取货 orderId={} riderId={}", orderId, task.getRiderId());
        return detail(orderId);
    }

    /**
     * 骑手送达：任务 3 已取货 → 4 已送达，订单 4 派送中 → 5 已完成，
     * 同时骑手 <b>在手单数 −1、累计完成数 +1</b>。
     *
     * <p><b>重复送达必须被拒，而且不能重复给骑手加完成数</b>：
     * 累计完成数直接关系到绩效与工资。所以判定不能靠「先查状态再判断」，
     * 而是靠 {@code arrive} 的 CAS（{@code WHERE status = 3}）——
     * 第二次调用影响 0 行，直接抛错，骑手的两个计数根本不会被碰。
     *
     * <p>两个计数的顺序也有讲究：先 {@code decreaseLoad} 再 {@code increaseTotal}。
     * decreaseLoad 带 {@code current_orders > 0} 守卫，返回 0 说明计数已经漂到 0
     * （历史数据问题），这时记一条 warn 但继续 —— 完成数还是要加的，
     * 那单确实送到了。反过来先加完成数就会在抛错时把两者搞成不一致。
     */
    @Transactional(rollbackFor = Exception.class)
    public DeliveryTaskVO arrive(Long orderId) {
        DeliveryTask task = requireTask(orderId);
        if (task.getStatus() == DeliveryTask.STATUS_ARRIVED) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "订单 " + orderNumberOf(orderId) + " 已经送达过了，不要重复操作；"
                            + "如果顾客没收到，请联系顾客核实");
        }
        if (task.getStatus() != DeliveryTask.STATUS_PICKED) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "订单 " + orderNumberOf(orderId) + " 当前是「" + DeliveryTask.nameOf(task.getStatus())
                            + "」，要取货之后才能点送达");
        }
        if (deliveryTaskMapper.arrive(orderId) != 1) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "订单 " + orderNumberOf(orderId) + " 的配送状态刚发生变化，请刷新后重试");
        }

        Long riderId = task.getRiderId();
        if (riderId != null) {
            if (riderMapper.decreaseLoad(riderId) != 1) {
                // 在手数已经是 0：计数漂移，记下来让人查，但不阻断送达（餐确实送到了）
                log.warn("送达时骑手在手数为 0，计数可能已漂移 riderId={} orderId={}", riderId, orderId);
            }
            riderMapper.increaseTotal(riderId);
            // 手上没单了就自动回到「空闲」：否则派单页会一直显示「配送中」，
            // 而剩余容量其实还是满的，商家会困惑「他没单为什么不能接」
            Rider rider = riderMapper.selectById(riderId);
            if (rider != null && rider.getCurrentOrders() != null && rider.getCurrentOrders() == 0) {
                riderMapper.updateStatus(riderId, Rider.STATUS_IDLE);
            }
        }

        int rows = orderMapper.complete(orderId);
        if (rows != 1) {
            log.warn("送达后订单状态未推进（可能已退款）orderId={}", orderId);
        }
        log.info("骑手送达 orderId={} riderId={}", orderId, riderId);
        return detail(orderId);
    }

    /**
     * 取消配送任务：待派(1) / 已派(2) → 已取消(5)。
     *
     * <p>已取货（3）之后不能取消：餐已经在路上，取消等于把餐丢了，
     * 该走的是订单退款流程。这条限制写在 SQL 的 {@code status IN (1,2)} 里，
     * 这里只在 CAS 失败后回读状态、把原因说清楚。
     *
     * <p>已派单的骑手要退一单运力：那是实打实被占住的一格。
     */
    @Transactional(rollbackFor = Exception.class)
    public DeliveryTaskVO cancel(Long orderId) {
        DeliveryTask task = requireTask(orderId);
        if (task.getStatus() == DeliveryTask.STATUS_PICKED) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "订单 " + orderNumberOf(orderId) + " 骑手已经取货在路上，不能取消配送；"
                            + "如果顾客要退，请走订单退款流程");
        }
        if (task.getStatus() == DeliveryTask.STATUS_ARRIVED) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "订单 " + orderNumberOf(orderId) + " 已经送达，不能取消配送");
        }
        Long riderId = task.getRiderId();
        if (deliveryTaskMapper.cancel(orderId) != 1) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "订单 " + orderNumberOf(orderId) + " 的配送任务是「"
                            + DeliveryTask.nameOf(task.getStatus()) + "」，无法取消");
        }
        if (riderId != null) {
            riderMapper.decreaseLoad(riderId);
            Rider rider = riderMapper.selectById(riderId);
            if (rider != null && rider.getCurrentOrders() != null && rider.getCurrentOrders() == 0) {
                riderMapper.updateStatus(riderId, Rider.STATUS_IDLE);
            }
        }
        log.info("取消配送 orderId={} riderId={} 原状态={}", orderId, riderId,
                DeliveryTask.nameOf(task.getStatus()));
        return detail(orderId);
    }

    // ==================================================================
    // 四、位置上报与轨迹
    // ==================================================================

    /**
     * 位置上报：追加一行到 {@code rider_location}。
     *
     * <p>三件事在这里做：
     * <ol>
     *   <li><b>骑手必须存在</b>：不存在的 riderId 直接拒，否则这张表会被垃圾数据填满；</li>
     *   <li><b>负速度归零</b>：设备静止时报负数（传感器噪声）是常态，存进去会让
     *       「平均速度」变成无意义的数。归零比报错好：这个点本身是有效的；</li>
     *   <li><b>坐标超出中国范围的极端脏点仍然入库</b>：DTO 已挡掉超出 ±90/±180 的值，
     *       但 (0,0) 是合法的经纬度，只能靠业务判断。这里不做地理栅栏 ——
     *       课程设计环境不该假设门店一定在中国；脏点由轨迹展示层按距离过滤。</li>
     * </ol>
     *
     * <p>不打事务：单条 insert，不需要（见后端规约「什么时候开事务」）。
     */
    public RiderLocation reportLocation(LocationReportDTO dto) {
        Rider rider = riderMapper.selectById(dto.getRiderId());
        if (rider == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "骑手不存在或已删除，无法上报位置");
        }

        RiderLocation location = new RiderLocation();
        location.setRiderId(dto.getRiderId());
        location.setOrderId(dto.getOrderId());
        location.setLatitude(dto.getLatitude());
        location.setLongitude(dto.getLongitude());
        BigDecimal speed = dto.getSpeed();
        if (speed != null && speed.compareTo(BigDecimal.ZERO) < 0) {
            speed = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        location.setSpeed(speed);
        location.setReportTime(LocalDateTime.now());
        riderLocationMapper.insert(location);
        return location;
    }

    /**
     * 某订单的完整轨迹：起点（门店）→ 途中上报点 → 终点（收货地址估算位置）。
     *
     * <p>起终点单独给，不塞进 points：它们不是骑手上报的点，没有时间与速度，
     * 混在数组里前端要靠 index 特判，一定会有人把门店画成「骑手到过这里」。
     * 终点标记 {@code endApproximate = true}，因为收货地址表没有经纬度。
     *
     * <p>{@code pathLengthKm} 用 Haversine 把相邻点累加，是「实际跑了多远」，
     * 与任务上的 {@code distanceKm}（起终点直线距离）不同 —— 两个数都在，
     * 正好能看出这单是否绕路。
     */
    public DeliveryTrackVO track(Long orderId) {
        DeliveryTask task = requireTask(orderId);
        DeliveryTrackVO vo = new DeliveryTrackVO();
        vo.setOrderId(orderId);
        Order order = orderMapper.selectById(orderId);
        vo.setOrderNumber(order == null ? null : order.getNumber());
        vo.setRiderId(task.getRiderId());
        if (task.getRiderId() != null) {
            Rider rider = riderMapper.selectById(task.getRiderId());
            vo.setRiderName(rider == null ? null : rider.getName());
        }

        DeliveryTrackVO.Point start = new DeliveryTrackVO.Point(
                SHOP_LAT, SHOP_LNG, null, null);
        DeliveryTrackVO.Point end = new DeliveryTrackVO.Point(
                SHOP_LAT.add(END_LAT_OFFSET).setScale(7, RoundingMode.HALF_UP),
                SHOP_LNG.add(END_LNG_OFFSET).setScale(7, RoundingMode.HALF_UP),
                null, null);
        vo.setStart(start);
        vo.setEnd(end);
        vo.setEndApproximate(Boolean.TRUE);

        List<RiderLocation> locations = riderLocationMapper.selectByOrder(orderId);
        List<DeliveryTrackVO.Point> points = new ArrayList<>(locations.size());
        for (RiderLocation location : locations) {
            points.add(new DeliveryTrackVO.Point(location.getLatitude(), location.getLongitude(),
                    location.getReportTime(), location.getSpeed()));
        }
        vo.setPoints(points);
        vo.setPointCount(points.size());
        vo.setPathLengthKm(pathLengthKm(points));
        return vo;
    }

    /** 把相邻上报点用 Haversine 累加成路径总长（km，两位小数）。 */
    private BigDecimal pathLengthKm(List<DeliveryTrackVO.Point> points) {
        if (points.size() < 2) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        double total = 0D;
        for (int i = 1; i < points.size(); i++) {
            DeliveryTrackVO.Point previous = points.get(i - 1);
            DeliveryTrackVO.Point current = points.get(i);
            total += haversineKm(previous.getLatitude(), previous.getLongitude(),
                    current.getLatitude(), current.getLongitude());
        }
        return BigDecimal.valueOf(total).setScale(2, RoundingMode.HALF_UP);
    }

    /** Haversine 球面距离（km）。地球平均半径取 6371 km。 */
    private double haversineKm(BigDecimal lat1, BigDecimal lng1, BigDecimal lat2, BigDecimal lng2) {
        if (lat1 == null || lng1 == null || lat2 == null || lng2 == null) {
            return 0D;
        }
        double radLat1 = Math.toRadians(lat1.doubleValue());
        double radLat2 = Math.toRadians(lat2.doubleValue());
        double deltaLat = radLat2 - radLat1;
        double deltaLng = Math.toRadians(lng2.doubleValue() - lng1.doubleValue());
        double a = Math.sin(deltaLat / 2) * Math.sin(deltaLat / 2)
                + Math.cos(radLat1) * Math.cos(radLat2)
                * Math.sin(deltaLng / 2) * Math.sin(deltaLng / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return 6371.0D * c;
    }

    // ==================================================================
    // 五、列表与总览
    // ==================================================================

    /** 待派单列表（等最久的排最前）。 */
    public List<DeliveryTaskVO> pendingList() {
        List<DeliveryTask> tasks = deliveryTaskMapper.selectPending(PENDING_LIMIT);
        return toVOList(tasks);
    }

    /** 全部配送任务（后台只读），新单在前。 */
    public List<DeliveryTaskVO> allTasks() {
        List<DeliveryTask> tasks = deliveryTaskMapper.selectAll(ALL_TASKS_LIMIT);
        return toVOList(tasks);
    }

    /** 单条任务详情（按订单号定位）。 */
    public DeliveryTaskVO detail(Long orderId) {
        DeliveryTask task = requireTask(orderId);
        return toVOList(Collections.singletonList(task)).get(0);
    }

    /**
     * 配送总览。
     *
     * <p>全部数字都由 SQL 聚合算好，不在 Java 里拉全表 —— 这些数每次打开页面都要，
     * 数据量会持续增长，聚合必须留在数据库。
     *
     * <p>{@code avgMinutes} 的口径见类注释；此处只做「null → 0」的兜底：
     * 一单都没送完时 AVG 返回 NULL，前端拿到 null 会显示空白，不如给 0。
     *
     * <p>{@code oldestPendingMinutes} 让人看出「卡了多久」：
     * 待派 3 单可能只是刚来，也可能是等了 20 分钟没人管，只看数量分不清。
     */
    public DeliveryOverviewVO overview() {
        DeliveryOverviewVO vo = new DeliveryOverviewVO();
        vo.setRiderTotal(riderService.countAll());
        vo.setRiderOnline(riderService.countOnline());
        vo.setRiderIdle(riderMapper.selectAvailable(Rider.MAX_LOAD).size());

        int pending = deliveryTaskMapper.countPending();
        vo.setPendingCount(pending);
        vo.setOldestPendingMinutes(pending == 0 ? 0L : oldestPendingMinutes());

        vo.setTodayDone(deliveryTaskMapper.countTodayDone());
        vo.setAvgMinutes(toScaled(deliveryTaskMapper.avgDeliveryMinutes(), 1));
        vo.setAvgDistanceKm(toScaled(deliveryTaskMapper.avgDistanceKm(), 2));
        return vo;
    }

    /** 最久的待派单等了多久（分钟）：直接取最早那条任务的创建时间。 */
    private Long oldestPendingMinutes() {
        List<DeliveryTask> pending = deliveryTaskMapper.selectPending(1);
        if (pending.isEmpty() || pending.get(0).getCreateTime() == null) {
            return 0L;
        }
        LocalDateTime created = pending.get(0).getCreateTime();
        long minutes = Duration.between(created, LocalDateTime.now()).toMinutes();
        return Math.max(0L, minutes);
    }

    /** 排行榜（供 Controller 直接透出，逻辑在 RiderService）。 */
    public List<RiderRankVO> rank() {
        return riderService.rank();
    }

    /**
     * 定时任务专用：扫「已建任务超过 N 分钟还没派出去」的单，逐单尝试自动派单。
     *
     * <p>放在 Service 而不是 Scheduler 里，是为了让 Scheduler 只剩一行调用 ——
     * 定时任务本身不该有业务逻辑，否则它没法被测试直接调用（后端规约：Service
     * 可以被定时任务和测试直接调用）。
     *
     * <p><b>单笔失败不影响其余</b>：运力不够时 autoAssign 会抛业务异常，
     * 这里 catch 住记 warn 继续下一单。一单派不出去就中断整轮扫描，
     * 会让排在它后面的单永远轮不到。
     *
     * @return 本轮成功派出的单数
     */
    public int autoAssignTimeoutPending(int minutes, int limit) {
        List<Long> orderIds = deliveryTaskMapper.selectTimeoutPendingOrderIds(minutes, limit);
        if (orderIds.isEmpty()) {
            return 0;
        }
        int assigned = 0;
        for (Long orderId : orderIds) {
            try {
                autoAssign(orderId);
                assigned++;
            } catch (BusinessException e) {
                // 运力不足是最常见的原因，属于预期内，记 warn 不记 error
                log.warn("定时自动派单跳过 orderId={}：{}", orderId, e.getMessage());
            } catch (Exception e) {
                log.error("定时自动派单异常 orderId={}", orderId, e);
            }
        }
        return assigned;
    }

    // ==================================================================
    // 内部工具
    // ==================================================================

    private DeliveryTask requireTask(Long orderId) {
        DeliveryTask task = orderId == null ? null : deliveryTaskMapper.selectByOrderId(orderId);
        if (task == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND,
                    "订单 " + orderId + " 还没有配送任务；支付成功后系统会自动创建，"
                            + "也可以手动点「创建任务」补建");
        }
        return task;
    }

    /** 取订单号用于提示文案；查不到就退回显示 id，不让提示里出现 null。 */
    private String orderNumberOf(Long orderId) {
        Order order = orderMapper.selectById(orderId);
        return order == null || order.getNumber() == null ? String.valueOf(orderId) : order.getNumber();
    }

    /**
     * 批量转 VO：一次性把骑手与订单查出来，避免 N+1。
     *
     * <p>任务列表 20 行，逐行查骑手 + 逐行查订单就是 40 次查询；
     * 这里各查一次（in 批量 + selectBatchIds），总共 3 次。
     */
    private List<DeliveryTaskVO> toVOList(List<DeliveryTask> tasks) {
        if (tasks.isEmpty()) {
            return Collections.emptyList();
        }
        Set<Long> riderIds = new HashSet<>();
        Set<Long> orderIds = new HashSet<>();
        for (DeliveryTask task : tasks) {
            if (task.getRiderId() != null) {
                riderIds.add(task.getRiderId());
            }
            orderIds.add(task.getOrderId());
        }

        Map<Long, Rider> riders = new HashMap<>();
        if (!riderIds.isEmpty()) {
            for (Rider rider : riderMapper.selectBatchIds(new ArrayList<>(riderIds))) {
                riders.put(rider.getId(), rider);
            }
        }
        Map<Long, Order> orders = new HashMap<>();
        if (!orderIds.isEmpty()) {
            for (Order order : orderMapper.selectBatchIds(new ArrayList<>(orderIds))) {
                orders.put(order.getId(), order);
            }
        }

        List<DeliveryTaskVO> result = new ArrayList<>(tasks.size());
        for (DeliveryTask task : tasks) {
            result.add(toVO(task, riders.get(task.getRiderId()), orders.get(task.getOrderId())));
        }
        return result;
    }

    private DeliveryTaskVO toVO(DeliveryTask task, Rider rider, Order order) {
        DeliveryTaskVO vo = new DeliveryTaskVO();
        vo.setId(task.getId());
        vo.setOrderId(task.getOrderId());
        vo.setStatus(task.getStatus());
        vo.setStatusText(DeliveryTask.nameOf(task.getStatus()));
        vo.setAssignTime(task.getAssignTime());
        vo.setPickupTime(task.getPickupTime());
        vo.setArriveTime(task.getArriveTime());
        vo.setCreateTime(task.getCreateTime());
        vo.setDistanceKm(task.getDistanceKm());
        vo.setRemark(task.getRemark());
        vo.setDurationMinutes(durationMinutes(task));

        if (order != null) {
            vo.setOrderNumber(order.getNumber());
            vo.setConsignee(order.getConsignee());
            vo.setPhone(order.getPhone());
            vo.setAddress(order.getAddress());
        }
        if (rider != null) {
            vo.setRiderId(rider.getId());
            vo.setRiderName(rider.getName());
            vo.setRiderPhone(rider.getPhone());
        } else if (task.getRiderId() != null) {
            // 骑手被删了但任务还在：给出可辨认的占位，不要让页面显示空白
            vo.setRiderId(task.getRiderId());
            vo.setRiderName("已删除骑手#" + task.getRiderId());
        }
        return vo;
    }

    /**
     * 已用时长（分钟）。
     *
     * <p>已送达 = 派单→送达；进行中 = 派单→现在；待派 = null（还没开始计时）。
     * 在服务端算而不是让前端减：前端拿到的是被 Jackson 格式化过的字符串，
     * 自己 new Date 会踩浏览器时区（服务端固定 Asia/Shanghai），
     * 算出来动辄差 8 小时，用户会以为系统坏了。
     */
    private Long durationMinutes(DeliveryTask task) {
        LocalDateTime start = task.getAssignTime();
        if (start == null) {
            return null;
        }
        LocalDateTime end = task.getArriveTime() == null ? LocalDateTime.now() : task.getArriveTime();
        long minutes = Duration.between(start, end).toMinutes();
        return Math.max(0L, minutes);
    }

    /** AVG 结果收敛成指定小数位；null → 0（前端不必判空）。 */
    private BigDecimal toScaled(BigDecimal value, int scale) {
        if (value == null) {
            return BigDecimal.ZERO.setScale(scale, RoundingMode.HALF_UP);
        }
        return value.setScale(scale, RoundingMode.HALF_UP);
    }

    /**
     * 起终点直线距离的估算值：门店到「收货地址估算点」的球面距离。
     *
     * <p>创建任务时就落库，避免每次列表都重算。因为终点是估算的，
     * 这个距离也带估算性质 —— 它用于给商家一个量级感（约 0.9 km），
     * 不用于计费。
     */
    private BigDecimal estimateDistanceKm() {
        BigDecimal endLat = SHOP_LAT.add(END_LAT_OFFSET).setScale(7, RoundingMode.HALF_UP);
        BigDecimal endLng = SHOP_LNG.add(END_LNG_OFFSET).setScale(7, RoundingMode.HALF_UP);
        double km = haversineKm(SHOP_LAT, SHOP_LNG, endLat, endLng);
        return BigDecimal.valueOf(km).setScale(2, RoundingMode.HALF_UP);
    }
}
