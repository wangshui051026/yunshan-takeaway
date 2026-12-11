package com.yunshan.finance.dto;

import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import lombok.Data;

import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/**
 * 报表查询入参：日期区间 + 趋势粒度。
 *
 * <p><b>日期用 String 接、用正则校验，而不是直接用 {@code LocalDate}</b>。
 * 原因：直接绑定 {@code LocalDate} 时，格式写错（{@code 2026/01/01}、{@code 20260101}）
 * 会在参数绑定阶段抛 {@code MethodArgumentTypeMismatchException}，
 * 被全局兜底成「服务器内部错误 500」——用户输错一个日期看到 500，会以为系统挂了。
 * 用 String + {@code @Pattern}，格式错误走 {@code BindException} 分支，
 * 返回 400 和这条注解上的中文提示。
 *
 * <p><b>from / to 都允许为空</b>：看板首屏要的是「默认最近 7 天」，
 * 前端不该为了拿默认值先算一遍日期。为空时由 Service 补默认区间，
 * 且 Service 会校验 {@code from <= to}、区间不超过一年——这些是跨字段约束，
 * 单字段注解表达不了。
 */
@Data
public class ReportQueryDTO {

    /**
     * 起始日期，格式 {@code yyyy-MM-dd}，含当天。
     *
     * <p>正则同时挡住 {@code 2026-13-45} 这种「格式对但日期不存在」的值吗？挡不住。
     * 那种值会在 {@code LocalDate.parse} 时抛异常，Service 里接住转成 400。
     * 两层各管一段：注解管格式，Service 管真实性。
     */
    @Pattern(regexp = "^\\d{4}-\\d{2}-\\d{2}$", message = "起始日期格式应为 yyyy-MM-dd，例如 2026-01-01")
    private String from;

    /** 结束日期，格式 {@code yyyy-MM-dd}，<b>含当天</b>（SQL 里已转成半开区间）。 */
    @Pattern(regexp = "^\\d{4}-\\d{2}-\\d{2}$", message = "结束日期格式应为 yyyy-MM-dd，例如 2026-01-31")
    private String to;

    /**
     * 趋势粒度：{@code day} / {@code week} / {@code month}，默认 {@code day}。
     *
     * <p>用正则限定三个值而不做枚举绑定：枚举绑定失败同样会抛类型转换异常变成 500，
     * 而这里的错误提示「粒度只能是 day / week / month」比 500 有用得多。
     * 大小写在 Service 里统一转小写，前端传 {@code DAY} 也能用。
     */
    @Pattern(regexp = "^[Dd][Aa][Yy]$|^[Ww][Ee][Ee][Kk]$|^[Mm][Oo][Nn][Tt][Hh]$",
            message = "粒度只能是 day / week / month")
    @Size(max = 8)
    private String granularity;

    /**
     * 把 {@code yyyy-MM-dd} 字符串解析成 {@code LocalDate}，失败时抛业务异常（400）。
     *
     * <p><b>为什么放在 DTO 里而不是各 Controller 自己写</b>：两个 Controller 有十几个
     * 接日期的接口，每个都写一遍 try-catch 必然出现「有的返回 400、有的返回 500」。
     * 解析失败转成 {@code BusinessException(PARAM_ERROR)} 这一步必须只有一份实现。
     *
     * <p><b>为什么不用 {@code @DateTimeFormat} 直接绑 LocalDate</b>：那会在参数绑定阶段
     * 抛 {@code MethodArgumentTypeMismatchException}，被全局兜底成 500。
     * 用户输错一个日期看到「服务器内部错误」会以为系统挂了。
     *
     * @param value    原始字符串，可为 null
     * @param fieldName 字段中文名，用于错误提示（"起始日期" / "结束日期" / "业务日期"）
     * @return 解析结果；{@code value} 为 null 或空白时返回 null（由调用方给默认区间）
     */
    public static LocalDate parseDate(String value, String fieldName) {
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        String text = value.trim();
        try {
            return LocalDate.parse(text, DateTimeFormatter.ISO_LOCAL_DATE);
        } catch (DateTimeParseException e) {
            throw new BusinessException(ErrorCode.PARAM_ERROR,
                    fieldName + "「" + text + "」不是一个有效日期，格式应为 yyyy-MM-dd，例如 2026-01-01");
        }
    }
}
