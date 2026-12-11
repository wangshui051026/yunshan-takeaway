package com.yunshan.engage.controller;

import com.yunshan.common.interceptor.AuthInterceptor;
import com.yunshan.common.result.Result;
import com.yunshan.engage.dto.ReservationCreateDTO;
import com.yunshan.engage.service.ReservationService;
import com.yunshan.engage.vo.ReservationVO;
import com.yunshan.engage.vo.TimeSlotVO;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;
import java.time.LocalDate;
import java.util.List;

/**
 * 顾客端预约（预约取餐时间）。
 *
 * <p>路径前缀 {@code /api/user/**} 决定只有顾客令牌能调（三端隔离由 AuthInterceptor 强制）。
 * Controller 只做接参 → 调 Service → 包 Result，业务规则全在 ReservationService。
 */
@RestController
@RequestMapping("/api/user/reservation")
public class UserReservationController {

    private final ReservationService reservationService;

    public UserReservationController(ReservationService reservationService) {
        this.reservationService = reservationService;
    }

    /** 创建预约：只收菜品 id 与数量，金额由后端按 DB 现价重算。 */
    @PostMapping
    public Result<ReservationVO> create(
            @RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
            @Valid @RequestBody ReservationCreateDTO dto) {
        ReservationVO vo = reservationService.create(userId, dto);
        return Result.ok(vo, "预约成功，商家确认后会通知你");
    }

    /** 我的预约；status 不传表示全部（1 待确认 2 已确认 3 已完成 4 已取消）。 */
    @GetMapping("/list")
    public Result<List<ReservationVO>> list(
            @RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
            @RequestParam(required = false) Integer status) {
        return Result.ok(reservationService.listMine(userId, status));
    }

    /** 取消预约：只能取消待确认/已确认的。 */
    @PostMapping("/{id}/cancel")
    public Result<ReservationVO> cancel(
            @RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
            @PathVariable Long id) {
        return Result.ok(reservationService.cancel(userId, id), "已取消预约");
    }

    /**
     * 可预约时段与余量。
     *
     * @param date 形如 {@code 2026-12-12}；格式不对由 Spring 抛 400，
     *             不用在这里写 try-catch（GlobalExceptionHandler 统一收敛）
     */
    @GetMapping("/time-slots")
    public Result<List<TimeSlotVO>> timeSlots(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return Result.ok(reservationService.timeSlots(date));
    }
}
