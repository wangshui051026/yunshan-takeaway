package com.yunshan.marketing.controller;

import com.yunshan.common.result.Result;
import com.yunshan.marketing.dto.CouponQueryDTO;
import com.yunshan.marketing.entity.CouponUseRecord;
import com.yunshan.marketing.mapper.CouponUseRecordMapper;
import com.yunshan.marketing.service.CouponService;
import com.yunshan.marketing.service.CouponTemplateService;
import com.yunshan.marketing.vo.CouponStatsVO;
import com.yunshan.marketing.vo.CouponTemplateVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 后台券监管：<b>只读</b>。
 *
 * <p><b>为什么后台没有任何写接口</b>：和菜品、套餐同一条边界（N-D04）——
 * 券的发行与停用归商家端独占。后台能改券，商家就会怀疑
 * 「为什么我的活动被人改了」，而这正是监管端最该避免的怀疑。
 * 后台要看的是「发了多少、用了多少、抵了多少钱」，是<b>事实</b>，不是操作入口。
 *
 * <p>这条边界是有测试断言的（{@code CouponTemplateTest} 里断言
 * {@code POST /api/admin/coupon/**} 返回 405/404），不是一句口头约定。
 *
 * <p>路径前缀 {@code /api/admin/**} 决定了只有后台令牌能调；商家令牌打过来一律 401。
 */
@RestController
@RequestMapping("/api/admin/coupon")
public class AdminCouponController {

    private final CouponTemplateService couponTemplateService;
    private final CouponService couponService;
    private final CouponUseRecordMapper couponUseRecordMapper;

    public AdminCouponController(CouponTemplateService couponTemplateService, CouponService couponService,
                                 CouponUseRecordMapper couponUseRecordMapper) {
        this.couponTemplateService = couponTemplateService;
        this.couponService = couponService;
        this.couponUseRecordMapper = couponUseRecordMapper;
    }

    /**
     * 全部券模板（含停用的）。
     *
     * <p>后台的默认视图是「全部」而不是「启用中」：监管要能看见停用的券，
     * 否则「商家发过的活动后来为什么停了」永远查不到。
     */
    @GetMapping("/template/list")
    public Result<List<CouponTemplateVO>> templates(CouponQueryDTO query) {
        return Result.ok(couponTemplateService.list(query, null));
    }

    @GetMapping("/template/{id}")
    public Result<CouponTemplateVO> template(@PathVariable Long id) {
        return Result.ok(couponTemplateService.detail(id));
    }

    /** 券统计汇总 + 按模板的效果明细。 */
    @GetMapping("/stats")
    public Result<CouponStatsVO> stats() {
        return Result.ok(couponService.stats());
    }

    /**
     * 核销流水（最近的若干条）。
     *
     * <p>limit 由服务端夹到 1–200：后台是人工查看，一次几百条已经足够，
     * 不设上限的话一个手误的 limit=1000000 就能把数据库拖慢。
     */
    @GetMapping("/records")
    public Result<List<CouponUseRecord>> records(@RequestParam(required = false) Integer limit) {
        int size = limit == null || limit < 1 ? 50 : Math.min(limit, 200);
        return Result.ok(couponUseRecordMapper.selectRecent(size));
    }
}
