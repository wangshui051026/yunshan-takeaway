package com.yunshan.shop.controller;

import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.common.result.Result;
import com.yunshan.common.vo.CursorPage;
import com.yunshan.shop.service.ShopOrderService;
import com.yunshan.user.entity.Order;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 商家端订单处理（M-02 / M-03）：接单、拒单、派送、完成。
 */
@RestController
@RequestMapping("/api/shop/order")
public class ShopOrderController {

    private final ShopOrderService shopOrderService;

    public ShopOrderController(ShopOrderService shopOrderService) {
        this.shopOrderService = shopOrderService;
    }

    /**
     * 订单列表（游标分页）。
     *
     * @param status 支持单个或逗号分隔多个（{@code status=3,4}）——
     *               商家最常看的是「进行中」，那是 3+4 两个状态。
     */
    @GetMapping("/list")
    public Result<CursorPage<Order>> list(@RequestParam(required = false) String status,
                                          @RequestParam(required = false) String cursor,
                                          @RequestParam(required = false) Integer size) {
        return Result.ok(shopOrderService.list(parseStatusList(status), cursor, size));
    }

    /** "3,4" → [3, 4]；空/非法值一律当「不筛」。 */
    private java.util.List<Integer> parseStatusList(String status) {
        if (status == null || status.trim().isEmpty()) {
            return java.util.Collections.emptyList();
        }
        java.util.List<Integer> list = new java.util.ArrayList<>();
        for (String part : status.split(",")) {
            String t = part.trim();
            if (t.isEmpty()) {
                continue;
            }
            try {
                list.add(Integer.parseInt(t));
            } catch (NumberFormatException e) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "订单状态参数不合法");
            }
        }
        return list;
    }

    @GetMapping("/{id}")
    public Result<Map<String, Object>> detail(@PathVariable Long id) {
        return Result.ok(shopOrderService.detail(id));
    }

    @PostMapping("/{id}/accept")
    public Result<Order> accept(@PathVariable Long id) {
        return Result.ok(shopOrderService.accept(id), "已接单");
    }

    @PostMapping("/{id}/reject")
    public Result<Order> reject(@PathVariable Long id,
                                @RequestParam(required = false) String reason) {
        return Result.ok(shopOrderService.reject(id, reason), "已拒单并退款");
    }

    /** 商家主动退款（2/3/4 → 7），拒单是它在 2 态的特例。 */
    @PostMapping("/{id}/refund")
    public Result<Order> refund(@PathVariable Long id, @RequestParam(required = false) String reason) {
        return Result.ok(shopOrderService.refund(id, reason));
    }

    @PostMapping("/{id}/deliver")
    public Result<Order> deliver(@PathVariable Long id) {
        return Result.ok(shopOrderService.deliver(id), "已开始派送");
    }

    @PostMapping("/{id}/complete")
    public Result<Order> complete(@PathVariable Long id) {
        return Result.ok(shopOrderService.complete(id), "订单已完成");
    }
}
