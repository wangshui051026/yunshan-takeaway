package com.yunshan.engage.controller;

import com.yunshan.common.result.Result;
import com.yunshan.engage.service.ReservationService;
import com.yunshan.engage.vo.ReservationVO;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/**
 * 商家端预约管理：看单、确认、完成。
 *
 * <p>放在 {@code /api/shop/**} 下有两个后果，都是想要的：
 * <ol>
 *   <li>只有商家令牌能调（三端隔离，顾客令牌打这里 401）；</li>
 *   <li>{@code ShopAuditAspect} 的切点匹配的是 {@code com.yunshan.shop.controller} 包，
 *       本类在 {@code com.yunshan.engage.controller} 下，<b>不会被自动审计</b>。
 *       这是刻意的：确认/完成预约是高频轻操作，进 operation_log 会把日志表灌满，
 *       而它们的业务影响可以由 reservation 表的 status + update_time 追溯。</li>
 * </ol>
 */
@RestController
@RequestMapping("/api/shop/reservation")
public class ShopReservationController {

    private final ReservationService reservationService;

    public ShopReservationController(ReservationService reservationService) {
        this.reservationService = reservationService;
    }

    /**
     * 预约单列表。
     *
     * @param status 1 待确认 2 已确认 3 已完成 4 已取消；不传为全部
     * @param date   只看某一天；不传为全部日期
     */
    @GetMapping("/list")
    public Result<List<ReservationVO>> list(@RequestParam(required = false) Integer status,
                                            @RequestParam(required = false)
                                            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return Result.ok(reservationService.listForShop(status, date));
    }

    /** 确认预约：1 → 2。 */
    @PostMapping("/{id}/confirm")
    public Result<ReservationVO> confirm(@PathVariable Long id) {
        return Result.ok(reservationService.confirm(id), "已确认预约");
    }

    /** 完成预约：2 → 3。 */
    @PostMapping("/{id}/complete")
    public Result<ReservationVO> complete(@PathVariable Long id) {
        return Result.ok(reservationService.complete(id), "预约已完成");
    }
}
