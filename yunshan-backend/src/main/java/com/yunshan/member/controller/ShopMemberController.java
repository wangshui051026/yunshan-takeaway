package com.yunshan.member.controller;

import com.yunshan.common.result.Result;
import com.yunshan.member.service.MemberLevelService;
import com.yunshan.member.service.ShopMemberService;
import com.yunshan.member.vo.MemberLevelRuleVO;
import com.yunshan.member.vo.PointsAccountVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 商家端会员看板（M-10）：会员列表、单个会员积分详情、等级规则。
 *
 * <p><b>只读</b>。商家没有调积分的权限 —— 积分能直接换钱，给商家开这个口子
 * 等于让他们能凭空造币。加扣分只在后台端（{@code AdminMemberController}）。
 *
 * <p>路径前缀 {@code /api/shop/member/} 由拦截器强制校验商家受众，
 * 后台令牌打这里会被 401。这个隔离有测试断言，不是「顺便」。
 */
@RestController
@RequestMapping("/api/shop/member")
public class ShopMemberController {

    private final ShopMemberService shopMemberService;
    private final MemberLevelService memberLevelService;

    public ShopMemberController(ShopMemberService shopMemberService, MemberLevelService memberLevelService) {
        this.shopMemberService = shopMemberService;
        this.memberLevelService = memberLevelService;
    }

    /**
     * 会员列表。
     *
     * @param sort  排序口径：{@code totalEarned}（默认，按累计积分）或 {@code level}（按等级）
     * @param level 只看某一档（1-5），不传看全部
     * @param size  条数，默认 50、最多 200
     */
    @GetMapping("/list")
    public Result<List<PointsAccountVO>> list(@RequestParam(required = false) String sort,
                                              @RequestParam(required = false) Integer level,
                                              @RequestParam(required = false) Integer size) {
        return Result.ok(shopMemberService.list(sort, level, size));
    }

    /**
     * 某个会员的积分详情（账户 + 最近流水）。
     *
     * @param logLimit 流水条数，默认 20
     */
    @GetMapping("/{userId}")
    public Result<Map<String, Object>> detail(@PathVariable Long userId,
                                              @RequestParam(required = false) Integer logLimit) {
        return Result.ok(shopMemberService.detail(userId, logLimit));
    }

    /**
     * 等级规则（商家也要知道「我的顾客里黄金算多大客户」）。
     *
     * <p>规则是公开信息，顾客端同样能看（{@code /api/user/points/account} 里带档位细节），
     * 所以这里不需要额外隐藏什么。
     */
    @GetMapping("/levels")
    public Result<List<MemberLevelRuleVO>> levels() {
        return Result.ok(memberLevelService.listRules());
    }
}
