package com.yunshan.member.controller;

import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.interceptor.AuthInterceptor;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.common.result.Result;
import com.yunshan.member.dto.PointsRedeemDTO;
import com.yunshan.member.service.PointsRedeemService;
import com.yunshan.member.service.PointsService;
import com.yunshan.member.vo.PointsAccountVO;
import com.yunshan.member.vo.PointsLogVO;
import com.yunshan.member.vo.PointsRedeemOptionVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 顾客端会员积分接口（C-10 / C-11）：我的账户、我的流水、可用积分、兑换项、执行兑换。
 *
 * <p>路径前缀 {@code /api/user/} 由 {@code AuthInterceptor} 强制校验顾客受众，
 * 所以这里不需要再判断「是不是本人」—— 令牌里的 userId 就是本人，
 * 所有接口都不接受「查别人」的参数（传了也没有可传的位置，这是刻意的）。
 *
 * <p><b>为什么「可用积分数」要单独一个接口</b>：下单页需要在用户输入金额时
 * 实时显示「本单最多可用 320 分（抵 3.20 元）」。如果让前端拉全量账户再自己算，
 * 「最多 50% 订单金额」这条规则就要在小程序里再实现一遍 —— 规则一改，
 * 两端算法必然错开一天。放在后端，前端只传金额、拿结果。
 */
@RestController
@RequestMapping("/api/user/points")
public class UserPointsController {

    private final PointsService pointsService;
    private final PointsRedeemService pointsRedeemService;

    public UserPointsController(PointsService pointsService, PointsRedeemService pointsRedeemService) {
        this.pointsService = pointsService;
        this.pointsRedeemService = pointsRedeemService;
    }

    /** 我的积分账户总览（余额/累计/等级/还差多少/折扣/进度）。首次访问自动初始化。 */
    @GetMapping("/account")
    public Result<PointsAccountVO> account(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId) {
        return Result.ok(pointsService.getAccount(userId));
    }

    /**
     * 我的积分流水。
     *
     * @param limit 条数，默认 20、最多 100（超出会被夹到上限，不报错）
     */
    @GetMapping("/logs")
    public Result<List<PointsLogVO>> logs(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
                                          @RequestParam(required = false, defaultValue = "20") Integer limit) {
        return Result.ok(pointsService.listLogs(userId, limit == null ? 20 : limit));
    }

    /**
     * 本单可用积分数与抵扣金额。
     *
     * <p>两个值一起返回（{@code maxPoints} 与 {@code deductAmount}）而不让前端自己换算：
     * 「100 积分 = 1 元」这条汇率只能有一个实现，
     * 否则小程序里写 0.01、后台写 1/100，总有一天算出不一样的钱。
     *
     * @param orderAmount 订单金额（元）。不传或 ≤ 0 时返回 0，
     *                    因为「没有订单」就没有「最多能用多少」
     */
    @GetMapping("/usable")
    public Result<Map<String, Object>> usable(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
                                              @RequestParam(required = false) BigDecimal orderAmount) {
        int maxPoints = pointsService.calcMaxUsablePoints(userId, orderAmount);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("balance", pointsService.balanceOf(userId));
        data.put("maxPoints", maxPoints);
        data.put("deductAmount", pointsService.calcPointsDeduct(maxPoints));
        // 汇率下发给前端做文案（「100 积分抵 1 元」），避免客户端硬编码 100
        data.put("pointsPerYuan", PointsService.POINTS_PER_YUAN);
        return Result.ok(data);
    }

    /** 可兑换项列表（含「够不够兑」标记，前端据此置灰）。 */
    @GetMapping("/redeem/options")
    public Result<List<PointsRedeemOptionVO>> redeemOptions(
            @RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId) {
        return Result.ok(pointsRedeemService.listOptions(userId));
    }

    /**
     * 执行兑换：扣积分 + 发券。
     *
     * <p>成功时返回的数据里带 {@code couponId} 与 {@code balance}，
     * 前端可以直接弹「兑换成功，已发放到我的优惠券」并把余额刷新，
     * 不必再发一次账户请求。
     */
    @PostMapping("/redeem")
    public Result<Map<String, Object>> redeem(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
                                              @Valid @RequestBody PointsRedeemDTO dto) {
        Long optionId = dto == null ? null : dto.getOptionId();
        if (optionId == null) {
            // 一期只支持「按档位兑换」；points 自由兑换留到二期，这里给明确提示
            throw new BusinessException(ErrorCode.PARAM_ERROR,
                    "请选择一个兑换项（optionId）后再提交，自由兑换暂未开放");
        }
        Long couponId = pointsRedeemService.redeem(userId, optionId);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("couponId", couponId);
        data.put("balance", pointsService.balanceOf(userId));
        return Result.ok(data, "兑换成功，优惠券已发放到「我的优惠券」");
    }
}
