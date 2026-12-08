package com.yunshan.shop.controller;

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

    /**
     * 解析状态筛选参数。
     *
     * <p>契约（与上面的注释、以及 api.md 保持一致）：**非法值一律当「不筛」，不报错**。
     *
     * <p>为什么选择「忽略」而不是「抛错」：
     * <ul>
     *   <li>这是<b>列表筛选</b>参数，不是写操作的输入。筛错了最坏结果是「多显示几行」，
     *       不是数据损坏；为它中断整个列表加载，代价不对等。</li>
     *   <li>真实踩过：前端曾把对象误传成 {@code status[size]=50}，
     *       后端抛 400 导致首屏弹一条「服务异常」，而列表其实是空的（被当成噪音）。
     *       如果当时是「忽略非法值 → 返回全量」，用户至少能看到数据。</li>
     *   <li>但如果全部片段都非法（例如 {@code status=abc}），
     *       说明调用方真的传错了——这时仍按「不筛」返回，比 400 更有用。</li>
     * </ul>
     *
     * <p>合法值域限制在 1..7（见 {@code OrderStatus}），超出范围的数字同样忽略，
     * 避免 {@code status=999} 悄悄返回空列表让人以为「没有订单」。
     */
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
                int value = Integer.parseInt(t);
                // 只收合法状态码，越界值忽略（不当成筛选条件）
                if (value >= 1 && value <= 7) {
                    list.add(value);
                }
            } catch (NumberFormatException e) {
                // 非数字片段（如 "abc" 或 axios 拼出来的 "status[size]"）直接跳过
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
