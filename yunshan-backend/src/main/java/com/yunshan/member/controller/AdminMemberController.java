package com.yunshan.member.controller;

import com.yunshan.common.interceptor.AuthInterceptor;
import com.yunshan.common.result.Result;
import com.yunshan.member.dto.PointsAdjustDTO;
import com.yunshan.member.entity.MemberLevelRule;
import com.yunshan.member.service.MemberLevelScheduler;
import com.yunshan.member.service.MemberLevelService;
import com.yunshan.member.service.PointsService;
import com.yunshan.member.vo.MemberLevelRuleVO;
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
import java.util.Map;

/**
 * 后台会员管理（A-09）：全局统计、手动调整积分、等级规则 CRUD。
 *
 * <p><b>为什么调分只在后台</b>：积分能直接换钱（100 分 = 1 元），
 * 商家侧开放加扣分等于给了造币权。所有调整必须留 reason 写进流水，
 * 事后能回答「这 300 分是谁为什么加的」。
 *
 * <p><b>为什么规则 CRUD 不做缓存</b>：规则只有 5 行、走唯一索引，
 * 加缓存的收益远小于「后台改完顾客还看旧折扣」带来的困惑。
 *
 * <p>路径前缀 {@code /api/admin/member/} 由拦截器强制校验后台受众。
 */
@RestController
@RequestMapping("/api/admin/member")
public class AdminMemberController {

    private final PointsService pointsService;
    private final MemberLevelService memberLevelService;
    private final MemberLevelScheduler memberLevelScheduler;

    public AdminMemberController(PointsService pointsService,
                                 MemberLevelService memberLevelService,
                                 MemberLevelScheduler memberLevelScheduler) {
        this.pointsService = pointsService;
        this.memberLevelService = memberLevelService;
        this.memberLevelScheduler = memberLevelScheduler;
    }

    /** 全局会员统计：各等级人数、发放总量、消耗总量、当前存量（口径见 Service 注释）。 */
    @GetMapping("/stats")
    public Result<Map<String, Object>> stats(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long adminId) {
        return Result.ok(pointsService.stats());
    }

    /**
     * 手动调整积分（补偿/处罚）。
     *
     * <p>返回调整后的余额，让操作员能立刻在弹窗里看到结果，
     * 不用回列表刷新一次确认。
     */
    @PostMapping("/points/adjust")
    public Result<Map<String, Object>> adjust(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long adminId,
                                              @Valid @RequestBody PointsAdjustDTO dto) {
        int balance = pointsService.adjust(dto.getUserId(), dto.getDelta(), dto.getReason());
        Map<String, Object> data = new java.util.LinkedHashMap<>();
        data.put("userId", dto.getUserId());
        data.put("delta", dto.getDelta());
        data.put("balance", balance);
        data.put("account", pointsService.getAccount(dto.getUserId()));
        return Result.ok(data, dto.getDelta() > 0
                ? "已为该会员增加 " + dto.getDelta() + " 积分"
                : "已为该会员扣减 " + (-dto.getDelta()) + " 积分");
    }

    /** 查看某个会员的积分流水（客服处理「我的积分怎么少了」时用）。 */
    @GetMapping("/points/{userId}/logs")
    public Result<List<com.yunshan.member.vo.PointsLogVO>> logs(
            @RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long adminId,
            @PathVariable Long userId,
            @RequestParam(required = false, defaultValue = "50") Integer limit) {
        return Result.ok(pointsService.listLogs(userId, limit == null ? 50 : limit));
    }

    /** 查看某个会员账户（后台会员卡片）。 */
    @GetMapping("/points/{userId}")
    public Result<com.yunshan.member.vo.PointsAccountVO> account(
            @RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long adminId,
            @PathVariable Long userId) {
        return Result.ok(pointsService.getAccount(userId));
    }

    /** 等级规则列表（后台表格）。 */
    @GetMapping("/levels")
    public Result<List<MemberLevelRuleVO>> levels(
            @RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long adminId) {
        return Result.ok(memberLevelService.listRules());
    }

    /** 新增一档等级规则。 */
    @PostMapping("/levels")
    public Result<MemberLevelRuleVO> createLevel(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long adminId,
                                                 @RequestBody MemberLevelRule rule) {
        return Result.ok(memberLevelService.createRule(rule), "等级规则已新增");
    }

    /** 修改一档等级规则（等级号本身不可改）。 */
    @PutMapping("/levels/{id}")
    public Result<MemberLevelRuleVO> updateLevel(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long adminId,
                                                 @PathVariable Long id,
                                                 @RequestBody MemberLevelRule rule) {
        return Result.ok(memberLevelService.updateRule(id, rule),
                "等级规则已更新，存量会员等级将在次日凌晨 2 点重算");
    }

    /** 删除一档等级规则（最低档与仍有会员的档位会被拒）。 */
    @DeleteMapping("/levels/{id}")
    public Result<Void> deleteLevel(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long adminId,
                                    @PathVariable Long id) {
        memberLevelService.deleteRule(id);
        return Result.ok(null, "等级规则已删除");
    }

    /**
     * 立即重算全量会员等级（改完规则不想等到凌晨时用）。
     *
     * <p>只回处理数与待复核数 —— 前者说明跑了多少人，后者说明还有多少人的等级
     * 与规则不一致（正常跑完应为 0）。两个数都返回，比只回「成功」有用得多。
     */
    @PostMapping("/levels/recalc")
    public Result<Map<String, Object>> recalc(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long adminId) {
        int processed = memberLevelScheduler.recalcNow();
        Map<String, Object> data = new java.util.LinkedHashMap<>();
        data.put("processed", processed);
        data.put("mismatched", memberLevelScheduler.countMismatched());
        return Result.ok(data, "已重算 " + processed + " 位会员的等级");
    }
}
