package com.yunshan.finance.controller;

import com.yunshan.common.interceptor.AuthInterceptor;
import com.yunshan.common.result.Result;
import com.yunshan.finance.dto.RefundApplyDTO;
import com.yunshan.finance.dto.ReportQueryDTO;
import com.yunshan.finance.service.FinanceReportService;
import com.yunshan.finance.service.RefundService;
import com.yunshan.finance.vo.CategorySalesVO;
import com.yunshan.finance.vo.FinanceDashboardVO;
import com.yunshan.finance.vo.HourlyDistributionVO;
import com.yunshan.finance.vo.PaymentMethodVO;
import com.yunshan.finance.vo.RefundRecordVO;
import com.yunshan.finance.vo.RetentionVO;
import com.yunshan.finance.vo.RevenueReportVO;
import com.yunshan.finance.vo.TrendPointVO;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 商家端财务：看板、各类报表、退款申请与退款记录、CSV 导出（路径前缀 {@code /api/shop/finance}）。
 *
 * <p><b>路径前缀即权限</b>：由 {@code AuthInterceptor} 按前缀强制 audience=shop，
 * 后台令牌打这里一律 401。Controller 本身不再做鉴权判断。
 *
 * <p><b>当前操作人从 {@code @RequestAttribute} 取，不从请求体取</b>：
 * 前端能自报"我是员工 3 号"，退款审计就失去意义。这与
 * {@code AuthInterceptor.ATTR_USER_ID} 的约定一致。
 *
 * <p><b>Controller 只做三件事</b>：接参 → 调 Service → 包 {@code Result}。
 * 日期解析、区间校验、百分比计算全在 Service / DTO 里，这里不写一个 if。
 *
 * <p><b>本类所有写操作（目前只有 {@code POST /refund}）都在
 * {@code com.yunshan.shop.controller} 包外</b>，因此不会被 {@code ShopAuditAspect}
 * 自动审计。退款本身有 {@code refund_record} 流水（含操作人、原因、单号）作为凭证，
 * 这条流水就是退款的审计记录。若将来需要并入统一的 {@code operation_log}，
 * 应当扩展切点表达式而不是在方法里手写一行 log——手写会漏。
 */
@RestController
@RequestMapping("/api/shop/finance")
public class ShopFinanceController {

    private final FinanceReportService financeReportService;
    private final RefundService refundService;

    public ShopFinanceController(FinanceReportService financeReportService, RefundService refundService) {
        this.financeReportService = financeReportService;
        this.refundService = refundService;
    }

    /** 财务看板：今日 / 本周 / 本月 + 环比 + 风险提示。 */
    @GetMapping("/dashboard")
    public Result<FinanceDashboardVO> dashboard() {
        return Result.ok(financeReportService.dashboard());
    }

    /**
     * 营收报表。
     *
     * @param from 起始日期 yyyy-MM-dd，可空（默认近 7 天）
     * @param to   结束日期 yyyy-MM-dd，可空（默认今天）
     */
    @GetMapping("/revenue")
    public Result<RevenueReportVO> revenue(@RequestParam(required = false) String from,
                                           @RequestParam(required = false) String to) {
        return Result.ok(financeReportService.revenue(
                ReportQueryDTO.parseDate(from, "起始日期"),
                ReportQueryDTO.parseDate(to, "结束日期")));
    }

    /**
     * 趋势。
     *
     * @param granularity day / week / month，默认 day
     */
    @GetMapping("/trend")
    public Result<List<TrendPointVO>> trend(@RequestParam(required = false) String from,
                                            @RequestParam(required = false) String to,
                                            @RequestParam(required = false) String granularity) {
        return Result.ok(financeReportService.trend(
                ReportQueryDTO.parseDate(from, "起始日期"),
                ReportQueryDTO.parseDate(to, "结束日期"),
                granularity));
    }

    /** 时段分布：固定 24 项，没单的小时补 0。 */
    @GetMapping("/hourly")
    public Result<List<HourlyDistributionVO>> hourly(@RequestParam(required = false) String date) {
        // 参数名 date 与 @DateTimeFormat 无关，统一走 DTO 的静态解析，错误提示才一致
        return Result.ok(financeReportService.hourly(
                ReportQueryDTO.parseDate(date, "统计日期")));
    }

    /** 分类销售（只统计单品，不含套餐）。 */
    @GetMapping("/category")
    public Result<List<CategorySalesVO>> category(@RequestParam(required = false) String from,
                                                  @RequestParam(required = false) String to) {
        return Result.ok(financeReportService.categorySales(
                ReportQueryDTO.parseDate(from, "起始日期"),
                ReportQueryDTO.parseDate(to, "结束日期")));
    }

    /**
     * 菜品销售排行。
     *
     * @param limit 取前几条，默认 10，服务端夹在 1..100
     */
    @GetMapping("/dish-ranking")
    public Result<List<Map<String, Object>>> dishRanking(@RequestParam(required = false) String from,
                                                         @RequestParam(required = false) String to,
                                                         @RequestParam(required = false) Integer limit) {
        return Result.ok(financeReportService.dishRanking(
                ReportQueryDTO.parseDate(from, "起始日期"),
                ReportQueryDTO.parseDate(to, "结束日期"),
                limit));
    }

    /** 支付方式分布。 */
    @GetMapping("/payment-methods")
    public Result<List<PaymentMethodVO>> paymentMethods(@RequestParam(required = false) String from,
                                                        @RequestParam(required = false) String to) {
        return Result.ok(financeReportService.paymentMethods(
                ReportQueryDTO.parseDate(from, "起始日期"),
                ReportQueryDTO.parseDate(to, "结束日期")));
    }

    /** 退款原因 TOP。 */
    @GetMapping("/refund-reasons")
    public Result<List<Map<String, Object>>> refundReasons(@RequestParam(required = false) String from,
                                                           @RequestParam(required = false) String to) {
        return Result.ok(financeReportService.refundReasons(
                ReportQueryDTO.parseDate(from, "起始日期"),
                ReportQueryDTO.parseDate(to, "结束日期")));
    }

    /** 星期几的下单规律：固定 7 项（周一到周日）。 */
    @GetMapping("/weekday")
    public Result<List<Map<String, Object>>> weekday(@RequestParam(required = false) String from,
                                                     @RequestParam(required = false) String to) {
        return Result.ok(financeReportService.weekdayPattern(
                ReportQueryDTO.parseDate(from, "起始日期"),
                ReportQueryDTO.parseDate(to, "结束日期")));
    }

    /** 复购分析。 */
    @GetMapping("/retention")
    public Result<RetentionVO> retention(@RequestParam(required = false) String from,
                                         @RequestParam(required = false) String to) {
        return Result.ok(financeReportService.retention(
                ReportQueryDTO.parseDate(from, "起始日期"),
                ReportQueryDTO.parseDate(to, "结束日期")));
    }

    /**
     * 申请退款（全额）。
     *
     * <p>规则全在 {@link RefundService#apply}：只有 2/3/4 可退、一单只退一次、
     * 成功后订单转 7。这里只负责把当前登录员工 id 传下去。
     *
     * <p>成功时返回退款记录（含退款单号），前端直接回显单号给操作员复核。
     */
    @PostMapping("/refund")
    public Result<RefundRecordVO> refund(@Valid @RequestBody RefundApplyDTO dto,
                                        @RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId) {
        RefundRecordVO vo = refundService.apply(dto.getOrderId(), dto.getReason(), 1, userId);
        return Result.ok(vo, "退款成功，退款单号 " + vo.getRefundNo());
    }

    /** 退款记录列表（按退款时间倒序）。 */
    @GetMapping("/refunds")
    public Result<List<RefundRecordVO>> refunds(@RequestParam(required = false) String from,
                                                @RequestParam(required = false) String to) {
        return Result.ok(refundService.listByRange(
                ReportQueryDTO.parseDate(from, "起始日期"),
                ReportQueryDTO.parseDate(to, "结束日期")));
    }

    /**
     * 导出 CSV。
     *
     * <p><b>返回 {@link ResponseEntity} 而不是 {@code Result}</b>：这个接口的响应体是文件，
     * 不是 JSON 包装的业务数据。浏览器靠 {@code Content-Type} + {@code Content-Disposition}
     * 触发下载，如果套一层 {@code Result} 用户会下到一个 JSON 文件。
     *
     * <p>异常路径仍然是 JSON：Service 抛 {@code BusinessException} 时，
     * {@code GlobalExceptionHandler} 会接管并返回 {@code Result}——所以"参数错返回 JSON、
     * 成功返回文件"是刻意的，前端按 {@code Content-Type} 区分即可。
     *
     * <p>文件名用 {@code yunshan-finance-<from>_<to>.csv}，带上区间便于归档；
     * ASCII 文件名 + {@code filename*=UTF-8''} 双写，兼容老浏览器。
     */
    @GetMapping("/export")
    public ResponseEntity<byte[]> export(@RequestParam(required = false) String from,
                                         @RequestParam(required = false) String to)
            throws UnsupportedEncodingException {
        LocalDate start = ReportQueryDTO.parseDate(from, "起始日期");
        LocalDate end = ReportQueryDTO.parseDate(to, "结束日期");
        String csv = financeReportService.exportCsv(start, end);

        // 导出实际使用的区间（可能被默认值补过），文件名要跟内容一致
        String usedFrom = start == null ? LocalDate.now().minusDays(6).toString() : start.toString();
        String usedTo = end == null ? LocalDate.now().toString() : end.toString();
        String fileName = "yunshan-finance-" + usedFrom + "_" + usedTo + ".csv";

        // UTF-8 BOM：不加的话 Excel 打开中文表头会是乱码。这是给 Excel 的兼容，不是编码问题
        byte[] body = ("\uFEFF" + csv).getBytes(StandardCharsets.UTF_8);
        String encoded = URLEncoder.encode(fileName, StandardCharsets.UTF_8.name()).replace("+", "%20");

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(new MediaType("text", "csv", StandardCharsets.UTF_8));
        headers.set(HttpHeaders.CONTENT_DISPOSITION,
                "attachment; filename=\"" + fileName + "\"; filename*=UTF-8''" + encoded);
        headers.setContentLength(body.length);
        // 报表每次都可能变（有人刚退款），不让中间层缓存
        headers.setCacheControl("no-store");
        return new ResponseEntity<>(body, headers, HttpStatus.OK);
    }
}
