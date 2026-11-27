package com.yunshan.shop.controller;

import com.yunshan.common.result.Result;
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

    @GetMapping("/list")
    public Result<List<Order>> list(@RequestParam(required = false) Integer status) {
        return Result.ok(shopOrderService.list(status));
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
