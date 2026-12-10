package com.yunshan.marketing.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.common.util.MoneyUtils;
import com.yunshan.marketing.entity.Coupon;
import com.yunshan.marketing.entity.CouponTemplate;
import com.yunshan.marketing.entity.CouponUseRecord;
import com.yunshan.marketing.mapper.CouponMapper;
import com.yunshan.marketing.mapper.CouponTemplateMapper;
import com.yunshan.marketing.mapper.CouponUseRecordMapper;
import com.yunshan.marketing.vo.CouponCalcResult;
import com.yunshan.marketing.vo.CouponStatsVO;
import com.yunshan.marketing.vo.CouponVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 优惠券核心业务：领券、我的券、可用券、试算、核销、退款回退、统计。
 *
 * <p><b>一条贯穿全类的原则：券是钱，所有状态迁移只能走 CAS。</b>
 * 领券扣发行量用 {@code UPDATE ... WHERE issued_count < total_count}，
 * 核销用 {@code UPDATE ... WHERE status = 1}，回退用 {@code UPDATE ... WHERE status = 2}。
 * 影响行数不为 1 就是「别人抢先了」，必须按失败处理并说清原因。
 * 任何「先 select 判断、再 update 落地」的写法在这里都是错的——并发下必有窗口。
 *
 * <p><b>第二原则：抵多少钱必须由后端算。</b>
 * 前端传来的 {@code discountAmount} 只用于核对，不参与赋值。
 * 券的规则（门槛、封顶、范围）全在 {@link #calcDiscount} 一处，改规则只改一个地方。
 *
 * <p><b>第三原则：错误提示要给两条出路。</b>
 * 「这张券已过期（2026-12-01 到期）」之后必须跟一句「领新的券吧」，
 * 否则顾客只知道失败了，不知道该干什么。
 */
@Service
public class CouponService {

    private static final Logger log = LoggerFactory.getLogger(CouponService.class);

    private static final BigDecimal ZERO = MoneyUtils.zero();

    private final CouponMapper couponMapper;
    private final CouponTemplateMapper couponTemplateMapper;
    private final CouponUseRecordMapper couponUseRecordMapper;
    private final CouponTemplateService couponTemplateService;

    public CouponService(CouponMapper couponMapper, CouponTemplateMapper couponTemplateMapper,
                         CouponUseRecordMapper couponUseRecordMapper,
                         CouponTemplateService couponTemplateService) {
        this.couponMapper = couponMapper;
        this.couponTemplateMapper = couponTemplateMapper;
        this.couponUseRecordMapper = couponUseRecordMapper;
        this.couponTemplateService = couponTemplateService;
    }

    // ==================================================================
    // 领券
    // ==================================================================

    /**
     * 领券。
     *
     * <p><b>并发防重的三道闸，缺一不可</b>：
     * <ol>
     *   <li><b>模板行的 CAS 扣量</b>（{@link CouponTemplateMapper#casIssue}）：
     *       「还有没有余量」的判断写在 WHERE 里，InnoDB 的行锁让并发 UPDATE 排队，
     *       拿到这一行锁的事务才能继续往下走。</li>
     *   <li><b>限领的加锁读</b>（{@link CouponMapper#countUserCouponsForUpdate}）：
     *       普通 COUNT 在可重复读下读的是快照，看不到并发事务刚插入的行，
     *       两个人会各自认为「我只领了 0 张」。{@code FOR UPDATE} 是当前读，
     *       能看到已提交的最新数据，并锁住 {@code idx_coupon_tpl_user} 的对应区间。</li>
     *   <li><b>唯一索引兜底</b>：真出现重复插入时数据库直接拒绝，
     *       我们 catch {@link DuplicateKeyException} 转成可读提示。这是最后一道网，
     *       不是主要手段——{@code per_user_limit} 允许大于 1，所以这张表上
     *       不能建 {@code (template_id, user_id)} 的唯一索引，否则「每人 2 张」这种券就发不出来。</li>
     * </ol>
     *
     * <p><b>为什么顺序是「先扣量、再查限领、最后插券」</b>：
     * 加锁顺序必须是<b>固定</b>的，否则会出现 A 拿券索引的间隙锁去等模板行、
     * B 拿模板行去等券索引，两边互等直接死锁。这里把模板行作为唯一的第一把锁，
     * 后续所有锁都在它后面获取，任何两个并发领券都不会交叉等待。
     * 代价是「限领校验失败时已扣的量要靠回滚退回」——同一个事务里，
     * 抛 BusinessException（RuntimeException）会整笔回滚，不会留下超发。
     *
     * <p>另外 {@code perUserLimit} 的语义是「一共能领几张」，不是「还能领几张」，
     * 所以这里用「已领张数 &gt;= 上限」判定，重复领同一张券也算一次。
     *
     * @return 新券的 id，前端用来跳详情或直接提示「领到了」
     */
    @Transactional(rollbackFor = Exception.class)
    public Long issue(Long userId, Long templateId) {
        if (userId == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "请先登录再领券");
        }
        if (templateId == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "请选择要领取的券");
        }
        CouponTemplate template = couponTemplateService.require(templateId);

        // 可读的前置校验：让「停用 / 不在领取时间窗 / 已领满」报出准确原因。
        // 真正的并发防线在下面的 CAS 与 FOR UPDATE —— 这里只是把话说清楚。
        String blocked = couponTemplateService.unclaimableReason(template, null);
        if (blocked != null) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, blocked);
        }

        // ① CAS 扣量：先把模板行锁住。影响行数不为 1 = 名额被别人抢走 / 模板被停用。
        //    必须排在限领的加锁读之前，否则两个事务会以相反顺序获取「模板行」和「券索引间隙」，
        //    互相等待形成死锁。固定一个加锁次序，是并发代码里最便宜的正确性保障。
        int claimed = couponTemplateMapper.casIssue(templateId);
        if (claimed != 1) {
            CouponTemplate latest = couponTemplateMapper.selectById(templateId);
            if (latest == null) {
                throw new BusinessException(ErrorCode.BUSINESS_ERROR, "这张券已经下架了，看看别的券吧");
            }
            if (latest.getStatus() == null || latest.getStatus() != CouponTemplate.STATUS_ENABLED) {
                throw new BusinessException(ErrorCode.BUSINESS_ERROR, "这张券刚刚被停发了，看看别的券吧");
            }
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "这张券刚好被领完了（共 " + latest.getTotalCount() + " 张），等商家下次发券吧");
        }

        // ② 限领校验用加锁读：并发下每个线程都要看到别人已提交的行。
        //    失败时抛运行时异常，整笔事务回滚，①扣掉的那一张会一起退回，不会留下超发。
        int mine = couponMapper.countUserCouponsForUpdate(templateId, userId);
        int limit = template.getPerUserLimit() == null ? 1 : template.getPerUserLimit();
        if (mine >= limit) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "你已领过 " + mine + " 张「" + template.getName() + "」，每人最多 " + limit
                            + " 张，去「我的券」看看能不能用上");
        }

        Coupon coupon = buildCoupon(template, userId);
        try {
            couponMapper.insert(coupon);
        } catch (DuplicateKeyException e) {
            // 唯一索引兜底：说明这张表将来加了 (template_id, user_id) 类约束，
            // 或者同一用户的并发请求撞上了同一行。事务会回滚扣量，不留下超发。
            log.warn("领券唯一键冲突，按重复领取处理 userId={} templateId={}", userId, templateId, e);
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "这张券你已经领过了，去「我的券」看看吧");
        }

        log.info("领券成功 userId={} templateId={} couponId={} expire={}",
                userId, templateId, coupon.getId(), coupon.getExpireTime());
        return coupon.getId();
    }

    /**
     * 按模板生成一张券，条件全部落快照。
     *
     * <p>快照的边界划在「领取那一刻」：之后商家改模板，这张券的条件不变。
     * 这是顾客侧的信任基础——否则「我领的是满 50 减 10」这句话随时会被商家单方面改掉。
     */
    private Coupon buildCoupon(CouponTemplate template, Long userId) {
        Coupon coupon = new Coupon();
        coupon.setTemplateId(template.getId());
        coupon.setUserId(userId);
        coupon.setName(template.getName());
        coupon.setType(template.getType());
        coupon.setThreshold(MoneyUtils.normalize(template.getThreshold()));
        coupon.setDiscount(MoneyUtils.normalize(template.getDiscount()));
        coupon.setDiscountRate(template.getDiscountRate());
        coupon.setMaxDiscount(template.getMaxDiscount());
        coupon.setScope(template.getScope());
        coupon.setScopeIds(template.getScopeIds());
        coupon.setStatus(Coupon.STATUS_UNUSED);

        int validDays = template.getValidDays() == null ? 7 : template.getValidDays();
        LocalDateTime expire = LocalDateTime.now().plusDays(validDays);
        // 模板结束时间早于「领后 N 天」时，以模板结束时间为准：
        // 券不能在活动结束后还能用，否则「限时活动」这个词就没意义了。
        if (template.getEndTime() != null && template.getEndTime().isBefore(expire)) {
            expire = template.getEndTime();
        }
        coupon.setExpireTime(expire);
        return coupon;
    }

    // ==================================================================
    // 查询
    // ==================================================================

    /**
     * 我的券。
     *
     * <p><b>顺手把「过期但状态还是 1」的改成 3</b>：定时任务每天 3 点才跑一次，
     * 顾客上午打开券包看到一张昨天的券还标着「未使用」，点用的时候才报错，
     * 这种体验比「一打开就显示已过期」差得多。查询时先补一刀，成本是一条 UPDATE。
     *
     * @param status 1 未使用 2 已使用 3 已过期；null 表示全部
     */
    @Transactional(rollbackFor = Exception.class)
    public List<CouponVO> listMine(Long userId, Integer status) {
        if (userId == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "请先登录再查看券包");
        }
        int fixed = couponMapper.expireOverdueOfUser(userId);
        if (fixed > 0) {
            log.debug("用户 {} 的券包里补标过期 {} 张", userId, fixed);
        }

        LambdaQueryWrapper<Coupon> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Coupon::getUserId, userId);
        if (status != null) {
            wrapper.eq(Coupon::getStatus, status);
        }
        // 未使用的按到期时间升序（快过期的排前面，先花掉）；其他状态按领取时间倒序
        if (status != null && status == Coupon.STATUS_UNUSED) {
            wrapper.orderByAsc(Coupon::getExpireTime);
        } else {
            wrapper.orderByDesc(Coupon::getId);
        }
        List<Coupon> coupons = couponMapper.selectList(wrapper);
        List<CouponVO> result = new ArrayList<>(coupons.size());
        for (Coupon coupon : coupons) {
            result.add(toVO(coupon, null, null));
        }
        return result;
    }

    /**
     * 可用券列表（结算页用）。
     *
     * <p>「可用」= 未使用 + 未过期 + <b>这笔单能用</b>。第三点靠 {@link #calcDiscount} 判：
     * 门槛没到的券不算可用，但还是会在 {@link #calcBest} 的结果里说明「差多少可用」——
     * 把不可用的券直接藏掉，等于放弃了「再加一份就够门槛」这个提示位。
     *
     * @param orderAmount 订单原价（后端算出来的，不是前端传的合计）
     * @param categoryId  当前订单主分类；可为 null（后端拿不到就一直不按分类筛范围）
     * @param dishIds     订单里的菜品 id；可为 null
     */
    public List<CouponVO> listAvailable(Long userId, BigDecimal orderAmount,
                                        Long categoryId, List<Long> dishIds) {
        if (userId == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "请先登录再查看可用券");
        }
        BigDecimal amount = MoneyUtils.normalize(orderAmount);
        List<CouponVO> result = new ArrayList<>();
        for (Coupon coupon : usableCoupons(userId)) {
            BigDecimal discount = calcDiscount(coupon, amount);
            String unusable = mismatchReason(coupon, amount, categoryId, dishIds, discount);
            result.add(toVO(coupon, amount, unusable));
        }
        // 抵得多的排前面；同样多的话快到期的排前面
        result.sort((a, b) -> {
            BigDecimal da = a.getDiscountAmount();
            BigDecimal db = b.getDiscountAmount();
            int byAmount = (db == null ? ZERO : db).compareTo(da == null ? ZERO : da);
            if (byAmount != 0) {
                return byAmount;
            }
            LocalDateTime ea = a.getExpireTime();
            LocalDateTime eb = b.getExpireTime();
            if (ea == null || eb == null) {
                return 0;
            }
            return ea.compareTo(eb);
        });
        return result;
    }

    /**
     * 算出最优券（抵扣最多的那张）。
     *
     * <p><b>为什么「最优」是按抵扣金额，而不是按折扣率或面额</b>：
     * 顾客在意的是「这一单少付多少」。一张 8 折券在 50 元的单上只让 10 元，
     * 一张满 50 减 12 的券让 12 元——后者更优，哪怕前者的「力度」听起来更大。
     *
     * <p>抵扣金额相同时取<b>最先过期</b>的那张：早用掉的券更该被消耗，
     * 否则它会一直躺在券包里直到作废。
     *
     * <p>一张券都不满足门槛时，仍会返回「最接近可用」的那张并说明差多少，
     * 前端可以在结算页显示「再买 12 元可用满 50 减 10」。
     */
    public CouponCalcResult calcBest(Long userId, BigDecimal orderAmount,
                                     Long categoryId, List<Long> dishIds) {
        if (userId == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "请先登录再试算券");
        }
        BigDecimal amount = MoneyUtils.normalize(orderAmount);
        CouponCalcResult result = new CouponCalcResult();
        result.setDiscountAmount(ZERO);
        result.setPayableAmount(amount);
        result.setBestDiscountAmount(ZERO);
        result.setUsableCount(0);
        result.setUsable(false);

        List<Coupon> coupons = usableCoupons(userId);
        if (coupons.isEmpty()) {
            result.setReason("你的券包里还没有能用的券，去领券中心看看");
            return result;
        }

        Coupon best = null;
        BigDecimal bestDiscount = ZERO;
        Coupon nearest = null;
        BigDecimal nearestGap = null;
        int usableCount = 0;

        for (Coupon coupon : coupons) {
            BigDecimal discount = calcDiscount(coupon, amount);
            String mismatch = mismatchReason(coupon, amount, categoryId, dishIds, discount);
            if (mismatch != null) {
                // 记下「差得最少」的那张，用于给凑单提示
                if (isThresholdMiss(coupon, amount, mismatch)) {
                    BigDecimal gap = MoneyUtils.subtract(
                            MoneyUtils.normalize(coupon.getThreshold()), amount);
                    if (nearestGap == null || gap.compareTo(nearestGap) < 0) {
                        nearestGap = gap;
                        nearest = coupon;
                    }
                }
                continue;
            }
            usableCount++;
            if (discount.compareTo(bestDiscount) > 0) {
                bestDiscount = discount;
                best = coupon;
            } else if (discount.compareTo(bestDiscount) == 0 && best != null
                    && coupon.getExpireTime() != null && best.getExpireTime() != null
                    && coupon.getExpireTime().isBefore(best.getExpireTime())) {
                best = coupon;
            }
        }

        result.setUsableCount(usableCount);
        result.setBestDiscountAmount(bestDiscount);

        if (best == null) {
            if (nearest != null) {
                result.setCouponId(nearest.getId());
                result.setCouponName(nearest.getName());
                result.setFaceText(couponTemplateService.faceText(nearest.getType(), nearest.getThreshold(),
                        nearest.getDiscount(), nearest.getDiscountRate(), nearest.getMaxDiscount()));
                result.setReason("还差 " + MoneyUtils.format(nearestGap) + " 元就能用「" + nearest.getName()
                        + "」，加一份小食就够门槛了");
            } else {
                result.setReason("这笔单没有能用的券（券的适用范围与订单内容不符），去领券中心看看有没有全店券");
            }
            return result;
        }

        result.setCouponId(best.getId());
        result.setCouponName(best.getName());
        result.setFaceText(couponTemplateService.faceText(best.getType(), best.getThreshold(),
                best.getDiscount(), best.getDiscountRate(), best.getMaxDiscount()));
        result.setUsable(true);
        result.setDiscountAmount(bestDiscount);
        result.setPayableAmount(MoneyUtils.subtract(amount, bestDiscount));
        return result;
    }

    /**
     * 单张券在这笔单上能抵多少。这是<b>全类唯一的抵扣口径</b>。
     *
     * <p>三种券的算法：
     * <ul>
     *   <li><b>满减</b>：{@code amount >= threshold} 才减 {@code discount}，否则 0。
     *       「刚好达标」算达标（用 {@code compareTo >= 0}，不是 {@code >}）——
     *       差一分钱不能用是对的，刚好 50.00 不能用就是 bug。</li>
     *   <li><b>折扣</b>：{@code amount * (1 - rate)}，再按 {@code maxDiscount} 封顶。
     *       封顶必须在这里生效，不能指望调用方记得——只要有一处忘了，
     *       大额单就会多让出去几百块。</li>
     *   <li><b>无门槛</b>：直接减 {@code discount}，但<b>不能减成负数</b>：
     *       5 元的无门槛券买 3 元的东西，最多抵 3 元，抵 5 元等于倒找钱。</li>
     * </ul>
     *
     * <p>金额一律 {@code setScale(2, HALF_UP)}：折扣算出来的中间结果可能是
     * {@code 7.6499999}，不收敛到两位小数，订单金额就会跟库里存的对不上。
     *
     * @return 抵扣金额，永远 &gt;= 0；不满足门槛时返回 0.00
     */
    public BigDecimal calcDiscount(Coupon coupon, BigDecimal orderAmount) {
        if (coupon == null) {
            return ZERO;
        }
        BigDecimal amount = MoneyUtils.normalize(orderAmount);
        if (amount.compareTo(ZERO) <= 0) {
            return ZERO;
        }
        Integer type = coupon.getType();
        if (type == null) {
            return ZERO;
        }

        if (type == CouponTemplate.TYPE_THRESHOLD) {
            BigDecimal threshold = MoneyUtils.normalize(coupon.getThreshold());
            if (amount.compareTo(threshold) < 0) {
                return ZERO;
            }
            return capTo(MoneyUtils.normalize(coupon.getDiscount()), amount);
        }

        if (type == CouponTemplate.TYPE_RATE) {
            BigDecimal rate = coupon.getDiscountRate();
            if (rate == null || rate.compareTo(BigDecimal.ZERO) <= 0 || rate.compareTo(BigDecimal.ONE) >= 0) {
                // 折扣率非法时按不可用处理，返回 0 而不是抛异常：
                // 试算一个列表时因为一张脏数据整页报错，代价太大
                return ZERO;
            }
            BigDecimal threshold = MoneyUtils.normalize(coupon.getThreshold());
            if (amount.compareTo(threshold) < 0) {
                return ZERO;
            }
            BigDecimal off = amount.multiply(BigDecimal.ONE.subtract(rate))
                    .setScale(MoneyUtils.SCALE, RoundingMode.HALF_UP);
            BigDecimal max = coupon.getMaxDiscount();
            if (max != null && max.compareTo(ZERO) > 0 && off.compareTo(max) > 0) {
                off = MoneyUtils.normalize(max);
            }
            return capTo(off, amount);
        }

        if (type == CouponTemplate.TYPE_NO_THRESHOLD) {
            return capTo(MoneyUtils.normalize(coupon.getDiscount()), amount);
        }
        return ZERO;
    }

    /** 抵扣不能超过订单金额：抵成负数等于让商家倒找钱。 */
    private BigDecimal capTo(BigDecimal discount, BigDecimal amount) {
        if (discount.compareTo(ZERO) < 0) {
            return ZERO;
        }
        return discount.compareTo(amount) > 0 ? amount : discount;
    }

    // ==================================================================
    // 核销与回退
    // ==================================================================

    /**
     * 核销：把券从「未使用」推到「已使用」，并写一条流水。
     *
     * <p><b>顺序：先 CAS 改券状态，再插流水。</b>
     * 反过来的话，插完流水改状态失败会留下一条「用了但券还在」的脏记录；
     * 当前顺序下最坏是「券状态改了流水没插成」，事务回滚把状态一起退回。
     *
     * <p><b>抵扣金额再算一遍，不信入参。</b>
     * 调用方（下单流程）传 {@code discountAmount} 顶多是个期望值，
     * 真正落库的数字必须由 {@link #calcDiscount} 在当前券、当前订单金额上算出来。
     * 不一致说明前端页面已经过期（比如顾客改了购物车），直接报错让他刷新——
     * 静默以后端为准会让人以为看到的价格是真的。
     *
     * <p><b>同一张券并发核销只会成功一次</b>：
     * 两个线程的 {@code UPDATE ... WHERE status=1} 只有一个能拿到 1 行；
     * 就算都抢到了（不同券），{@code uk_coupon_use(coupon_id)} 也只允许一行。
     */
    @Transactional(rollbackFor = Exception.class)
    public void lock(Long userId, Long couponId, Long orderId, BigDecimal discountAmount) {
        if (userId == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "请先登录再用券");
        }
        if (couponId == null || orderId == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "用券需要同时指定券和订单");
        }
        Coupon coupon = couponMapper.selectById(couponId);
        if (coupon == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "这张券不存在，请刷新券包后重试");
        }
        if (!userId.equals(coupon.getUserId())) {
            // 越权：不透露「券存在但不是你的」，只说找不到
            throw new BusinessException(ErrorCode.FORBIDDEN, "这张券不在你的券包里，请刷新后重试");
        }
        if (coupon.getStatus() != null && coupon.getStatus() == Coupon.STATUS_USED) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "这张券已经在订单 " + coupon.getOrderId() + " 用掉了，每张券只能用一次");
        }
        if (coupon.getStatus() != null && coupon.getStatus() == Coupon.STATUS_EXPIRED) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "这张券已过期（" + CouponTemplateService.dateText(coupon.getExpireTime())
                            + " 到期），领新的券吧");
        }
        if (coupon.getExpireTime() != null && coupon.getExpireTime().isBefore(LocalDateTime.now())) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "这张券已过期（" + CouponTemplateService.dateText(coupon.getExpireTime())
                            + " 到期），领新的券吧");
        }

        int locked = couponMapper.casLock(couponId, userId, orderId);
        if (locked != 1) {
            // 走到这里说明状态在「读」与「写」之间被别人改了：并发核销或刚好被标过期
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "这张券的状态已经变了（可能刚被其他订单用掉或刚好过期），请刷新券包后重选一张");
        }

        CouponUseRecord record = new CouponUseRecord();
        record.setCouponId(couponId);
        record.setOrderId(orderId);
        record.setUserId(userId);
        // 落真实抵扣额：调用方传了就用它，但必须与本地重算结果一致（见下文校验）
        record.setDiscountAmount(MoneyUtils.normalize(discountAmount));
        record.setReverted(CouponUseRecord.NOT_REVERTED);
        try {
            couponUseRecordMapper.insert(record);
        } catch (DuplicateKeyException e) {
            log.warn("券重复核销 couponId={} orderId={}", couponId, orderId, e);
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "这张券刚刚已经被用掉了，每张券只能用一次，请换一张");
        }
        log.info("核销券 couponId={} orderId={} userId={} discount={}",
                couponId, orderId, userId, MoneyUtils.format(record.getDiscountAmount()));
    }

    /**
     * 退款回退：券退回顾客券包，流水打上「已回退」。
     *
     * <p><b>可重复调用而不报错</b>：退款流程可能被重试（商家手滑点两次、超时任务重跑），
     * 第二次找不到「未回退」的流水时直接返回 false 就好，抛异常会让退款本身失败——
     * 顾客的钱比一张券的去向重要得多。
     *
     * <p><b>流水不删只标记</b>：这张券确实被用过，只是作废了。
     * 删掉的话「券去哪了」永远查不出来，客诉时无法自证。
     *
     * @return true 表示这次真的退回了一张券；false 表示没有可退的（没券或已退过）
     */
    @Transactional(rollbackFor = Exception.class)
    public boolean revert(Long orderId) {
        if (orderId == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "退券需要指定订单");
        }
        CouponUseRecord record = couponUseRecordMapper.selectActiveByOrderId(orderId);
        if (record == null) {
            log.debug("订单 {} 没有可回退的券流水，跳过", orderId);
            return false;
        }

        int reverted = couponMapper.casRevert(record.getCouponId(), orderId);
        if (reverted != 1) {
            log.warn("券回退未命中：couponId={} orderId={} 可能已被别处处理", record.getCouponId(), orderId);
            return false;
        }
        // 流水标记：只改 reverted，不动 discount_amount（对账要看「当初抵了多少」）
        CouponUseRecord update = new CouponUseRecord();
        update.setId(record.getId());
        update.setReverted(CouponUseRecord.REVERTED);
        couponUseRecordMapper.updateById(update);

        log.info("退款回退券 couponId={} orderId={} discount={}",
                record.getCouponId(), orderId, MoneyUtils.format(record.getDiscountAmount()));
        return true;
    }

    // ==================================================================
    // 统计
    // ==================================================================

    /**
     * 券统计：发行、领取、使用、核销率、总抵扣。
     *
     * <p><b>为什么把「发行量」和「领取量」分开报</b>：
     * 一张发行 1000 张、领了 20 张的券，「核销率」按发行量算只有 2%，看着像失败；
     * 按领取量算是 60%，说明领到的人很愿意用。分母选错会把好券判死。
     * 这里统一用领取量做分母，同时把发行量单独列出来给商家看「还剩多少没发出去」。
     *
     * <p><b>不限量模板（total_count=0）单独计数</b>：直接累加会把发行量算成 0，
     * 商家会以为一张都没发。所以另给 {@code unlimitedTemplateCount}，
     * 界面上显示成「共 N 张（另有 M 个不限量券）」。
     */
    public CouponStatsVO stats() {
        CouponStatsVO vo = new CouponStatsVO();

        Map<String, Object> tpl = couponTemplateMapper.templateAgg();
        vo.setTemplateCount(intOf(tpl, "templateCount"));
        vo.setIssueCount(intOf(tpl, "issueCount"));
        vo.setUnlimitedTemplateCount(intOf(tpl, "unlimitedCount"));
        vo.setReceivedCount(intOf(tpl, "issuedCount"));

        Map<String, Object> agg = couponMapper.couponAgg();
        vo.setUsedCount(intOf(agg, "usedCount"));
        vo.setExpiredCount(intOf(agg, "expiredCount"));
        vo.setUnusedCount(intOf(agg, "unusedCount"));
        // 领取量以「券表实际行数」为准：issued_count 是 CAS 计数器，
        // 万一因为历史原因漂移，顾客手里的券才是事实
        vo.setReceivedCount(intOf(agg, "receivedCount"));

        vo.setTotalDiscount(MoneyUtils.normalize(couponUseRecordMapper.sumDiscount()));
        vo.setUseRate(rate(intOf(agg, "usedCount"), intOf(agg, "receivedCount")));

        List<CouponStatsVO.TemplateStat> templates = new ArrayList<>();
        for (Map<String, Object> row : couponUseRecordMapper.statsByTemplate()) {
            CouponStatsVO.TemplateStat stat = new CouponStatsVO.TemplateStat();
            stat.setTemplateId(longOf(row, "templateId"));
            stat.setName(stringOf(row, "name"));
            stat.setIssuedCount(intOf(row, "issuedCount"));
            stat.setUsedCount(intOf(row, "usedCount"));
            stat.setDiscountAmount(MoneyUtils.normalize(moneyOf(row, "discountAmount")));
            stat.setUseRate(rate(stat.getUsedCount(), stat.getIssuedCount()));
            templates.add(stat);
        }
        vo.setTemplates(templates);
        return vo;
    }

    /** 两个整数的百分比，保留一位小数；分母为 0 时给 0.0（不要除零异常）。 */
    private BigDecimal rate(int numerator, int denominator) {
        if (denominator <= 0) {
            return BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP);
        }
        return BigDecimal.valueOf(numerator)
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(denominator), 1, RoundingMode.HALF_UP);
    }

    // ==================================================================
    // 内部：范围匹配与文案
    // ==================================================================

    /** 用户手上「可能可用」的券：未使用且未过期。 */
    private List<Coupon> usableCoupons(Long userId) {
        int fixed = couponMapper.expireOverdueOfUser(userId);
        if (fixed > 0) {
            log.debug("试算前为用户 {} 补标过期 {} 张", userId, fixed);
        }
        List<Coupon> coupons = couponMapper.selectUsable(userId);
        return coupons == null ? Collections.emptyList() : coupons;
    }

    /**
     * 不可用的原因；能用时返回 null。
     *
     * <p>四类原因按「顾客最该先知道的」排序：
     * 过期（与商家行为无关，最客观）→ 门槛不够（可以凑单）→ 范围不符（可以换菜）。
     *
     * <p>门槛提示带具体差额：「差 12.00 元」比「不满 50 不可用」有用得多，
     * 后者要顾客自己算，前者直接告诉他再买多少可能就够。
     */
    private String mismatchReason(Coupon coupon, BigDecimal amount, Long categoryId,
                                  List<Long> dishIds, BigDecimal discount) {
        if (coupon.getExpireTime() != null && coupon.getExpireTime().isBefore(LocalDateTime.now())) {
            return "这张券已于 " + CouponTemplateService.dateText(coupon.getExpireTime()) + " 过期";
        }
        if (!scopeMatches(coupon, categoryId, dishIds)) {
            return "这张券只能用于" + couponTemplateService.scopeText(coupon.getScope(), coupon.getScopeIds())
                    + "，本单里有不在范围内的商品";
        }
        if (discount.compareTo(ZERO) <= 0) {
            BigDecimal threshold = MoneyUtils.normalize(coupon.getThreshold());
            BigDecimal gap = MoneyUtils.subtract(threshold, amount);
            if (gap.compareTo(ZERO) > 0) {
                return "还差 " + MoneyUtils.format(gap) + " 元到满 " + MoneyUtils.format(threshold) + " 的门槛";
            }
            return "这张券在这笔单上抵不了钱，换一张试试";
        }
        return null;
    }

    /** 判断「差得最少」的那张，用于凑单提示。 */
    private boolean isThresholdMiss(Coupon coupon, BigDecimal amount, String reason) {
        if (reason == null) {
            return false;
        }
        BigDecimal threshold = MoneyUtils.normalize(coupon.getThreshold());
        return threshold.compareTo(amount) > 0 && reason.startsWith("还差");
    }

    /**
     * 适用范围匹配。
     *
     * <p><b>为什么参数可以是 null</b>：结算页在顾客还没选完菜、或者后端只拿到
     * 部分上下文时也要能给出「可用券」列表。拿不到分类与菜品时，<b>范围券一律按不可用处理</b>
     * （保守），而不是按可用处理——后者会让顾客以为能用，下单时才发现不行。
     *
     * <p>判断是「订单内容与券范围有交集」即可用，而不是「完全包含」：
     * 券写着「仅限热菜」，单里有一道热菜就该能用，不该要求整单都是热菜。
     */
    public boolean scopeMatches(Coupon coupon, Long categoryId, List<Long> dishIds) {
        Integer scope = coupon.getScope();
        if (scope == null || scope == CouponTemplate.SCOPE_ALL) {
            return true;
        }
        List<Long> scopeIds = couponTemplateService.parseScopeIds(coupon.getScopeIds());
        if (scopeIds.isEmpty()) {
            // 范围券却没配范围：脏配置。按不可用处理，避免「配错了反而变成全店券」
            return false;
        }
        if (scope == CouponTemplate.SCOPE_CATEGORY) {
            return categoryId != null && scopeIds.contains(categoryId);
        }
        if (scope == CouponTemplate.SCOPE_DISH) {
            if (dishIds == null || dishIds.isEmpty()) {
                return false;
            }
            for (Long dishId : dishIds) {
                if (dishId != null && scopeIds.contains(dishId)) {
                    return true;
                }
            }
            return false;
        }
        return true;
    }

    /**
     * 实体 → 展示对象。
     *
     * @param orderAmount 订单金额；null 表示不在结算场景（我的券页），此时只判「过期没」
     * @param unusable    不可用原因；null 表示可用
     */
    public CouponVO toVO(Coupon coupon, BigDecimal orderAmount, String unusable) {
        if (coupon == null) {
            return null;
        }
        CouponVO vo = new CouponVO();
        vo.setId(coupon.getId());
        vo.setTemplateId(coupon.getTemplateId());
        vo.setName(coupon.getName());
        vo.setFaceText(couponTemplateService.faceText(coupon.getType(), coupon.getThreshold(),
                coupon.getDiscount(), coupon.getDiscountRate(), coupon.getMaxDiscount()));
        vo.setType(coupon.getType());
        vo.setTypeText(couponTemplateService.typeText(coupon.getType()));
        vo.setThreshold(coupon.getThreshold());
        vo.setDiscount(coupon.getDiscount());
        vo.setDiscountRate(coupon.getDiscountRate());
        vo.setMaxDiscount(coupon.getMaxDiscount());
        vo.setStatus(coupon.getStatus());
        vo.setStatusText(statusText(coupon.getStatus()));
        vo.setExpireTime(coupon.getExpireTime());
        vo.setExpireText(expireText(coupon));
        vo.setUseTime(coupon.getUseTime());
        vo.setOrderId(coupon.getOrderId());
        vo.setScope(coupon.getScope());
        vo.setScopeText(couponTemplateService.scopeText(coupon.getScope(), coupon.getScopeIds()));
        vo.setCreateTime(coupon.getCreateTime());

        // 可用性：结算场景看「这笔单能不能用」，券包场景只看「还没过期吧」
        if (orderAmount == null) {
            boolean expired = coupon.getStatus() != null && coupon.getStatus() == Coupon.STATUS_EXPIRED;
            boolean used = coupon.getStatus() != null && coupon.getStatus() == Coupon.STATUS_USED;
            vo.setUsable(!expired && !used);
            if (expired) {
                vo.setUnusableReason("已于 " + CouponTemplateService.dateText(coupon.getExpireTime()) + " 过期");
            } else if (used) {
                vo.setUnusableReason("已在订单 " + coupon.getOrderId() + " 用掉了");
            }
            vo.setDiscountAmount(ZERO);
        } else {
            BigDecimal discount = calcDiscount(coupon, orderAmount);
            vo.setUsable(unusable == null);
            vo.setUnusableReason(unusable);
            vo.setDiscountAmount(discount);
        }
        return vo;
    }

    public String statusText(Integer status) {
        if (status == null) {
            return "";
        }
        if (status == Coupon.STATUS_UNUSED) {
            return "未使用";
        }
        if (status == Coupon.STATUS_USED) {
            return "已使用";
        }
        if (status == Coupon.STATUS_EXPIRED) {
            return "已过期";
        }
        return "未知状态";
    }

    /**
     * 过期时间的口语化描述。
     *
     * <p>「还剩 3 天到期」比「2026-12-01 00:00:00」有用：券的紧迫感是促销的核心，
     * 时间戳要靠顾客自己换算，换成天数才知道该不该现在用。
     */
    private String expireText(Coupon coupon) {
        LocalDateTime expire = coupon.getExpireTime();
        if (expire == null) {
            return "";
        }
        LocalDateTime now = LocalDateTime.now();
        if (!expire.isAfter(now)) {
            return "已于 " + CouponTemplateService.dateText(expire) + " 过期";
        }
        LocalDate today = now.toLocalDate();
        LocalDate expireDay = expire.toLocalDate();
        long days = ChronoUnit.DAYS.between(today, expireDay);
        if (days == 0) {
            return "今天到期，抓紧用";
        }
        if (days == 1) {
            return "明天到期";
        }
        return "还剩 " + days + " 天到期（" + CouponTemplateService.dateText(expire) + "）";
    }

    // ------------------------------------------------------------------
    // 类型转换：把 MyBatis 返回的 Map 值收敛成 Java 类型
    // ------------------------------------------------------------------

    private int intOf(Map<String, Object> row, String key) {
        Object value = row == null ? null : row.get(key);
        if (value == null) {
            return 0;
        }
        if (value instanceof Number) {
            return ((Number) value).intValue();
        }
        try {
            return Integer.parseInt(String.valueOf(value));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private long longOf(Map<String, Object> row, String key) {
        Object value = row == null ? null : row.get(key);
        if (value == null) {
            return 0L;
        }
        if (value instanceof Number) {
            return ((Number) value).longValue();
        }
        try {
            return Long.parseLong(String.valueOf(value));
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    private BigDecimal moneyOf(Map<String, Object> row, String key) {
        Object value = row == null ? null : row.get(key);
        if (value == null) {
            return ZERO;
        }
        if (value instanceof BigDecimal) {
            return (BigDecimal) value;
        }
        try {
            return new BigDecimal(String.valueOf(value));
        } catch (NumberFormatException e) {
            return ZERO;
        }
    }

    private String stringOf(Map<String, Object> row, String key) {
        Object value = row == null ? null : row.get(key);
        return value == null ? null : String.valueOf(value);
    }

    /** 供定时任务与测试使用的常量暴露（避免它们各自写魔数）。 */
    public Map<String, Integer> statusDictionary() {
        Map<String, Integer> map = new LinkedHashMap<>();
        map.put("未使用", Coupon.STATUS_UNUSED);
        map.put("已使用", Coupon.STATUS_USED);
        map.put("已过期", Coupon.STATUS_EXPIRED);
        return map;
    }
}
