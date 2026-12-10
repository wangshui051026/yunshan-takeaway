package com.yunshan.marketing.controller;

import com.yunshan.common.interceptor.AuthInterceptor;
import com.yunshan.common.result.Result;
import com.yunshan.marketing.dto.CouponQueryDTO;
import com.yunshan.marketing.service.CouponService;
import com.yunshan.marketing.service.CouponTemplateService;
import com.yunshan.marketing.vo.CouponCalcResult;
import com.yunshan.marketing.vo.CouponTemplateVO;
import com.yunshan.marketing.vo.CouponVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * 顾客端券中心：领券、我的券、可用券、试算最优券。
 *
 * <p><b>四个接口对应小程序里两个页面的真实用法</b>：
 * <ul>
 *   <li>领券中心页：{@code template/list} 拉可领的券 → 点「领取」打 {@code claim}；</li>
 *   <li>我的券页：{@code mine} 按状态切换标签；</li>
 *   <li>结算页：{@code available} 列出这张单能用的券，{@code best} 算「默认帮我选哪张」。</li>
 * </ul>
 * 拆分而不是做一个大接口合并返回：结算页每次改数量都要重算，
 * 而我的券页要支持「已使用/已过期」标签，两者的入参与刷新时机完全不同。
 *
 * <p>当前用户一律从 {@code @RequestAttribute(AuthInterceptor.ATTR_USER_ID)} 取，
 * 不信任任何前端传来的 userId——否则改一个参数就能用别人的券。
 */
@RestController
@RequestMapping("/api/user/coupon")
public class UserCouponController {

    private final CouponService couponService;
    private final CouponTemplateService couponTemplateService;

    public UserCouponController(CouponService couponService, CouponTemplateService couponTemplateService) {
        this.couponService = couponService;
        this.couponTemplateService = couponTemplateService;
    }

    /**
     * 领券中心：只列「启用中」的模板。
     *
     * <p>把 {@code status=1} 写死在服务端而不是让前端传：
     * 停用的券不该出现在顾客的领券页里，这条是产品口径，不是筛选条件。
     * 个人的「已领 N 张 / 能不能再领」会在每行回填，顾客不用点进去才知道领满了。
     */
    @GetMapping("/center")
    public Result<List<CouponTemplateVO>> center(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
                                                 @RequestParam(required = false) Integer type,
                                                 @RequestParam(required = false) Integer page,
                                                 @RequestParam(required = false) Integer pageSize) {
        CouponQueryDTO query = new CouponQueryDTO();
        query.setStatus(1);
        query.setType(type);
        query.setPage(page);
        query.setPageSize(pageSize);
        return Result.ok(couponTemplateService.list(query, userId));
    }

    /**
     * 领券。
     *
     * <p>并发安全由 Service 的三道闸保证（CAS 扣量 / 加锁读 / 唯一索引兜底），
     * Controller 只负责把模板 id 传下去。
     */
    @PostMapping("/claim/{templateId}")
    public Result<Long> claim(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
                              @PathVariable Long templateId) {
        Long couponId = couponService.issue(userId, templateId);
        return Result.ok(couponId, "领到了，去「我的券」看看");
    }

    /**
     * 我的券。
     *
     * @param status 1 未使用 2 已使用 3 已过期；不传返回全部。
     *               查询时会顺便把「已过期但状态还是未使用」的券修正成已过期，
     *               所以顾客不会看到一张没法用的券还标着「未使用」。
     */
    @GetMapping("/mine")
    public Result<List<CouponVO>> mine(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
                                       @RequestParam(required = false) Integer status) {
        return Result.ok(couponService.listMine(userId, status));
    }

    /**
     * 这张单能用的券。
     *
     * @param orderAmount 订单<b>原价</b>，由后端下单流程算出来后传给前端再传回来；
     *                    券的抵扣永远由后端按这个金额重算，前端的数字只用于展示。
     * @param categoryId  订单主分类，用于范围券匹配；拿不到可不传（范围券会被判为不可用）
     * @param dishIds     订单里的菜品 id，逗号分隔
     */
    @GetMapping("/available")
    public Result<List<CouponVO>> available(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
                                            @RequestParam BigDecimal orderAmount,
                                            @RequestParam(required = false) Long categoryId,
                                            @RequestParam(required = false) String dishIds) {
        return Result.ok(couponService.listAvailable(userId, orderAmount, categoryId, parseIds(dishIds)));
    }

    /**
     * 试算最优券：结算页「默认帮我选一张」。
     *
     * <p>返回的是<b>建议</b>，最终用哪张由顾客决定；但无论选哪张，
     * 真正的抵扣额都会在核销时由后端重算（见 {@code CouponService#lock}）。
     */
    @GetMapping("/best")
    public Result<CouponCalcResult> best(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
                                         @RequestParam BigDecimal orderAmount,
                                         @RequestParam(required = false) Long categoryId,
                                         @RequestParam(required = false) String dishIds) {
        return Result.ok(couponService.calcBest(userId, orderAmount, categoryId, parseIds(dishIds)));
    }

    /**
     * "12,15,17" → [12, 15, 17]。
     *
     * <p>非法片段静默丢弃而不是报错：这是展示型参数，一个手误不该让整个结算页 400。
     * 真正会因为范围不符而拿到「不可用」的结论，那才是准确的反馈。
     */
    private List<Long> parseIds(String raw) {
        List<Long> ids = new ArrayList<>();
        if (raw == null || raw.trim().isEmpty()) {
            return ids;
        }
        for (String part : raw.split(",")) {
            String trimmed = part.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            try {
                ids.add(Long.valueOf(trimmed));
            } catch (NumberFormatException ignored) {
                // 忽略非法片段
            }
        }
        return ids;
    }
}
