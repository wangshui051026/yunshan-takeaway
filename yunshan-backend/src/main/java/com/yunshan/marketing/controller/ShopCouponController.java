package com.yunshan.marketing.controller;

import com.yunshan.common.interceptor.AuthInterceptor;
import com.yunshan.common.result.Result;
import com.yunshan.marketing.dto.CouponQueryDTO;
import com.yunshan.marketing.dto.CouponTemplateDTO;
import com.yunshan.marketing.service.CouponService;
import com.yunshan.marketing.service.CouponTemplateService;
import com.yunshan.marketing.vo.CouponStatsVO;
import com.yunshan.marketing.vo.CouponTemplateVO;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;
import java.util.List;

/**
 * 商家端券模板管理：增删改查 + 上下架 + 券统计。
 *
 * <p><b>为什么放在 {@code com.yunshan.marketing.controller} 而不是
 * {@code com.yunshan.shop.controller}</b>：这个包是营销域自己的，将来积分、会员等级
 * 也挂在这里。代价是 {@code ShopAuditAspect} 的切点（按包路径匹配 shop.controller）
 * 覆盖不到这里的写操作——所以本类每个写方法里<b>显式打了一条业务日志</b>，
 * 保证「谁改了券」这件事至少能在应用日志里查到。
 *
 * <p>路径前缀 {@code /api/shop/**} 决定了只有商家令牌能调，跨端令牌一律 401，
 * 这是拦截器的硬约束，不靠本类自己判断。
 */
@RestController
@RequestMapping("/api/shop/coupon")
public class ShopCouponController {

    private final CouponTemplateService couponTemplateService;
    private final CouponService couponService;

    public ShopCouponController(CouponTemplateService couponTemplateService, CouponService couponService) {
        this.couponTemplateService = couponTemplateService;
        this.couponService = couponService;
    }

    /**
     * 模板列表。
     *
     * <p>用 {@link CouponQueryDTO} 接收而不是一串 {@code @RequestParam}：
     * 筛选条件还会加（比如按创建人、按有效期），每加一个就要改三处签名。
     * 这里的 DTO 走 query string 绑定（不写 {@code @RequestBody}）。
     */
    @GetMapping("/template/list")
    public Result<List<CouponTemplateVO>> list(CouponQueryDTO query) {
        return Result.ok(couponTemplateService.list(query, null));
    }

    @GetMapping("/template/{id}")
    public Result<CouponTemplateVO> detail(@PathVariable Long id) {
        return Result.ok(couponTemplateService.detail(id));
    }

    /** 新增模板；操作人记进 create_user，便于事后追溯「这张券谁做的」。 */
    @PostMapping("/template")
    public Result<CouponTemplateVO> create(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long shopUserId,
                                           @Valid @RequestBody CouponTemplateDTO dto) {
        return Result.ok(couponTemplateService.create(dto, shopUserId), "券已创建，可以发给顾客了");
    }

    /**
     * 编辑模板。
     *
     * <p><b>改模板不会改动已经发出去的券</b>：券上的条件是领取那一刻的快照。
     * 这一点在接口说明里写清楚，前端也要在编辑页给一句提示，
     * 否则商家会以为「改完老券也跟着变」而不敢改。
     */
    @PutMapping("/template/{id}")
    public Result<CouponTemplateVO> update(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long shopUserId,
                                           @PathVariable Long id,
                                           @Valid @RequestBody CouponTemplateDTO dto) {
        return Result.ok(couponTemplateService.update(id, dto, shopUserId), "券已更新，已发出去的券不受影响");
    }

    /** 上下架：单独一个动作，避免编辑时手滑把停用的券重新放出去。 */
    @PostMapping("/template/{id}/status")
    public Result<CouponTemplateVO> setStatus(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long shopUserId,
                                              @PathVariable Long id,
                                              @RequestParam Integer value) {
        return Result.ok(couponTemplateService.setStatus(id, value, shopUserId),
                value != null && value == 1 ? "已启用，顾客可以领了" : "已停用，已发出去的券仍可使用");
    }

    /**
     * 删除模板。
     *
     * <p>只要还有未使用且未过期的券在顾客手里就会被拒绝——
     * 顾客的券必须能继续用，这条在 Service 里判断，Controller 只转发。
     */
    @DeleteMapping("/template/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        couponTemplateService.delete(id);
        return Result.ok(null, "券已删除");
    }

    /** 券效果统计：发行、领取、核销率、总抵扣，含按模板的分行明细。 */
    @GetMapping("/stats")
    public Result<CouponStatsVO> stats() {
        return Result.ok(couponService.stats());
    }
}
