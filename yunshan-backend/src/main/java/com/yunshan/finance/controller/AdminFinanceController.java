package com.yunshan.finance.controller;

import com.yunshan.common.interceptor.AuthInterceptor;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.common.result.Result;
import com.yunshan.finance.dto.ReportQueryDTO;
import com.yunshan.finance.service.FinanceReportService;
import com.yunshan.finance.service.ReconciliationService;
import com.yunshan.finance.service.RefundService;
import com.yunshan.finance.vo.CategorySalesVO;
import com.yunshan.finance.vo.DailyReconciliationVO;
import com.yunshan.finance.vo.FinanceDashboardVO;
import com.yunshan.finance.vo.HourlyDistributionVO;
import com.yunshan.finance.vo.PaymentMethodVO;
import com.yunshan.finance.vo.RefundRecordVO;
import com.yunshan.finance.vo.RetentionVO;
import com.yunshan.finance.vo.RevenueReportVO;
import com.yunshan.finance.vo.TrendPointVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 后台端财务（路径前缀 {@code /api/admin/finance}）。
 *
 * <h3>为什么报表接口和商家端"重复"了一遍</h3>
 * <p>不多写任何业务代码，只是把同一个 {@link FinanceReportService} 暴露成另一条路径。
 * 复用的是 Service，不是代码拷贝。必须分开的理由是<b>受众隔离</b>：
 * <ul>
 *   <li>路径前缀决定谁能调（{@code AuthInterceptor} 按前缀校验 audience）；</li>
 *   <li>商家令牌打 {@code /api/admin/**} 必须 401，这是有测试断言的硬约束；</li>
 *   <li>后台要能看到全量数据（含对账、封账），商家端不该看到这些能力。</li>
 * </ul>
 * 如果让商家端直接调后台接口，就得在方法里判断 audience——那是把权限散进业务代码，
 * 迟早漏一个。
 *
 * <h3>后台的定位是「只读 + 监管」</h3>
 * <p>所以这里<b>没有退款申请</b>：退款是商家对自己订单的处理动作。后台如果需要强制退款，
 * 走的是商家端接口 + 后台账号登录商家端，或者将来的"争议处理"流程——
 * 那是新业务，不该悄悄塞进财务报表模块。
 *
 * <p>后台唯一"写"的三件事是对账状态：封账、解封。它们写的是
 * {@code daily_reconciliation.locked}，不碰任何业务数据。
 */
@RestController
@RequestMapping("/api/admin/finance")
public class AdminFinanceController {

    private final FinanceReportService financeReportService;
    private final ReconciliationService reconciliationService;
    private final RefundService refundService;

    public AdminFinanceController(FinanceReportService financeReportService,
                                  ReconciliationService reconciliationService,
                                  RefundService refundService) {
        this.financeReportService = financeReportService;
        this.reconciliationService = reconciliationService;
        this.refundService = refundService;
    }

    // ---------------- 看板与报表（与商家端同源同口径） ----------------

    /** 全平台财务看板。 */
    @GetMapping("/dashboard")
    public Result<FinanceDashboardVO> dashboard() {
        return Result.ok(financeReportService.dashboard());
    }

    @GetMapping("/revenue")
    public Result<RevenueReportVO> revenue(@RequestParam(required = false) String from,
                                           @RequestParam(required = false) String to) {
        return Result.ok(financeReportService.revenue(
                ReportQueryDTO.parseDate(from, "起始日期"),
                ReportQueryDTO.parseDate(to, "结束日期")));
    }

    @GetMapping("/trend")
    public Result<List<TrendPointVO>> trend(@RequestParam(required = false) String from,
                                            @RequestParam(required = false) String to,
                                            @RequestParam(required = false) String granularity) {
        return Result.ok(financeReportService.trend(
                ReportQueryDTO.parseDate(from, "起始日期"),
                ReportQueryDTO.parseDate(to, "结束日期"),
                granularity));
    }

    @GetMapping("/hourly")
    public Result<List<HourlyDistributionVO>> hourly(@RequestParam(required = false) String date) {
        return Result.ok(financeReportService.hourly(
                ReportQueryDTO.parseDate(date, "统计日期")));
    }

    @GetMapping("/category")
    public Result<List<CategorySalesVO>> category(@RequestParam(required = false) String from,
                                                  @RequestParam(required = false) String to) {
        return Result.ok(financeReportService.categorySales(
                ReportQueryDTO.parseDate(from, "起始日期"),
                ReportQueryDTO.parseDate(to, "结束日期")));
    }

    @GetMapping("/dish-ranking")
    public Result<List<Map<String, Object>>> dishRanking(@RequestParam(required = false) String from,
                                                         @RequestParam(required = false) String to,
                                                         @RequestParam(required = false) Integer limit) {
        return Result.ok(financeReportService.dishRanking(
                ReportQueryDTO.parseDate(from, "起始日期"),
                ReportQueryDTO.parseDate(to, "结束日期"),
                limit));
    }

    @GetMapping("/payment-methods")
    public Result<List<PaymentMethodVO>> paymentMethods(@RequestParam(required = false) String from,
                                                        @RequestParam(required = false) String to) {
        return Result.ok(financeReportService.paymentMethods(
                ReportQueryDTO.parseDate(from, "起始日期"),
                ReportQueryDTO.parseDate(to, "结束日期")));
    }

    @GetMapping("/refund-reasons")
    public Result<List<Map<String, Object>>> refundReasons(@RequestParam(required = false) String from,
                                                           @RequestParam(required = false) String to) {
        return Result.ok(financeReportService.refundReasons(
                ReportQueryDTO.parseDate(from, "起始日期"),
                ReportQueryDTO.parseDate(to, "结束日期")));
    }

    @GetMapping("/weekday")
    public Result<List<Map<String, Object>>> weekday(@RequestParam(required = false) String from,
                                                     @RequestParam(required = false) String to) {
        return Result.ok(financeReportService.weekdayPattern(
                ReportQueryDTO.parseDate(from, "起始日期"),
                ReportQueryDTO.parseDate(to, "结束日期")));
    }

    @GetMapping("/retention")
    public Result<RetentionVO> retention(@RequestParam(required = false) String from,
                                         @RequestParam(required = false) String to) {
        return Result.ok(financeReportService.retention(
                ReportQueryDTO.parseDate(from, "起始日期"),
                ReportQueryDTO.parseDate(to, "结束日期")));
    }

    /**
     * 退款记录（后台视角，跨全部商家）。
     *
     * <p>放在后台而不是"商家端才有"：退款是资金流出，监管方必须能看到全量，
     * 而不是只看某一家店愿意给的那部分。
     */
    @GetMapping("/refunds")
    public Result<List<RefundRecordVO>> refunds(@RequestParam(required = false) String from,
                                                @RequestParam(required = false) String to) {
        return Result.ok(refundService.listByRange(
                ReportQueryDTO.parseDate(from, "起始日期"),
                ReportQueryDTO.parseDate(to, "结束日期")));
    }

    // ---------------- 对账 ----------------

    /**
     * 对账列表（区间内已生成的日期，倒序）。
     *
     * <p><b>不补空行</b>：没生成和零收入是两件事，补全 0 会让财务以为那天真没生意，
     * 从而漏掉「忘了生成」这个真问题。缺口靠日期不连续一眼看出来。
     */
    @GetMapping("/reconciliation")
    public Result<List<DailyReconciliationVO>> reconciliationList(
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to) {
        return Result.ok(reconciliationService.listRange(
                ReportQueryDTO.parseDate(from, "起始日期"),
                ReportQueryDTO.parseDate(to, "结束日期")));
    }

    /**
     * 生成（或重算）某天的对账。
     *
     * <p><b>为什么必须有这个接口，尽管清单里没列</b>：定时任务只负责「昨天」，
     * 而封账要求这一天的对账行已经存在（封什么？）。没有手动生成入口，
     * 一旦某天的定时任务失败（库挂了、服务重启）就永远补不回来——
     * 对账列表里那天永远空着，而封账点不了、核对也没得核。
     * 这是让整套对账形成闭环的必要一环，不是多余能力。
     *
     * <p>幂等：重算覆盖同一天；<b>已封账的会被拒绝</b>（{@code locked=0} 写进 SQL 的
     * WHERE 条件，由数据库判定）。
     */
    @PostMapping("/reconciliation/{date}/build")
    public Result<DailyReconciliationVO> build(@PathVariable String date) {
        LocalDate bizDate = ReportQueryDTO.parseDate(date, "业务日期");
        return Result.ok(reconciliationService.buildDaily(bizDate),
                "已生成 " + bizDate + " 的对账");
    }

    /**
     * 某天的对账。
     *
     * <p>没有生成过时返回 404 + 一句能照着做的提示，而不是返回全 0 的空对象：
     * 全 0 看起来像"这天没生意"，会让人做出错误判断。
     */
    @GetMapping("/reconciliation/{date}")
    public Result<DailyReconciliationVO> reconciliation(@PathVariable String date) {
        LocalDate bizDate = ReportQueryDTO.parseDate(date, "业务日期");
        DailyReconciliationVO vo = reconciliationService.getDaily(bizDate);
        if (vo == null) {
            return Result.fail(ErrorCode.NOT_FOUND,
                    "日期 " + bizDate + " 还没有对账记录，请先生成这一天的对账");
        }
        return Result.ok(vo);
    }

    /**
     * 封账：锁定这一天的数字，之后不许重算。
     *
     * <p>幂等：已经封过的再点一次返回成功（不弹错误），前端可以放心重试。
     */
    @PostMapping("/reconciliation/{date}/lock")
    public Result<DailyReconciliationVO> lock(@PathVariable String date) {
        LocalDate bizDate = ReportQueryDTO.parseDate(date, "业务日期");
        return Result.ok(reconciliationService.lock(bizDate), "已封账，之后的自动对账不会再改动这一天");
    }

    /**
     * 解封：管理员纠错用，解封后可重算。
     *
     * <p>必须带 {@code reason}——不是形式主义：解封意味着「已报出去的财务数字要重报」，
     * 这是需要交代的动作。理由会连同操作人 id 一起记进 WARN 日志
     * （{@code grep "解封日对账"} 可拉出全部解封记录）。
     *
     * <p>操作人 id 从令牌取，不从参数取：否则谁解封的查不出来。
     */
    @PostMapping("/reconciliation/{date}/unlock")
    public Result<DailyReconciliationVO> unlock(@PathVariable String date,
                                                @RequestParam(required = false) String reason,
                                                @RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long adminId) {
        LocalDate bizDate = ReportQueryDTO.parseDate(date, "业务日期");
        return Result.ok(reconciliationService.unlock(bizDate, adminId, reason),
                "已解封，这一天可以重新对账。本次解封已记录操作人与原因");
    }

    /**
     * 核对某天：冻结值 vs 当前库实时重算值，返回差异明细。
     *
     * <p>没有差异时 {@code hasDiff=false} 且 {@code diffMessages} 为空数组；
     * 有差异时逐条说明差在哪个字段、差多少。这不是"校验通过/失败"的二元判断——
     * 差 0.01 元（四舍五入）和差 1200 元（漏了一笔流水）需要完全不同的处理。
     */
    @GetMapping("/reconciliation/{date}/verify")
    public Result<DailyReconciliationVO> verify(@PathVariable String date) {
        LocalDate bizDate = ReportQueryDTO.parseDate(date, "业务日期");
        DailyReconciliationVO vo = reconciliationService.verify(bizDate);
        String msg = Boolean.TRUE.equals(vo.getHasDiff())
                ? "发现 " + vo.getDiffCount() + " 处差异，请查看明细"
                : "核对一致，对账记录与当前数据没有差异";
        return Result.ok(vo, msg);
    }
}
