package com.yunshan.user.controller;

import com.yunshan.common.interceptor.AuthInterceptor;
import com.yunshan.common.result.Result;
import com.yunshan.common.vo.CursorPage;
import com.yunshan.user.dto.OrderSubmitDTO;
import com.yunshan.user.dto.PayDTO;
import com.yunshan.user.entity.Order;
import com.yunshan.user.service.UserOrderService;
import com.yunshan.user.vo.OrderSubmitVO;
import com.yunshan.user.vo.PayVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;
import java.util.List;
import java.util.Map;

/**
 * 下单与支付（U-06 / U-07）。
 */
@RestController
@RequestMapping("/api/user/order")
public class UserOrderController {

    private final UserOrderService userOrderService;

    public UserOrderController(UserOrderService userOrderService) {
        this.userOrderService = userOrderService;
    }

    @PostMapping("/submit")
    public Result<OrderSubmitVO> submit(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
                                        @Valid @RequestBody OrderSubmitDTO dto) {
        return Result.ok(userOrderService.submit(userId, dto));
    }

    /** 模拟支付：请求体可省略，默认用下单时选的支付方式。 */
    @PostMapping("/{id}/pay")
    public Result<PayVO> pay(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
                             @PathVariable Long id,
                             @RequestBody(required = false) PayDTO dto) {
        Integer payMethod = dto == null ? null : dto.getPayMethod();
        String idemKey = dto == null ? null : dto.getIdempotencyKey();
        return Result.ok(userOrderService.pay(userId, id, payMethod, idemKey));
    }

    /** 顾客主动取消待付款订单（1 → 6）。 */
    @PostMapping("/{id}/cancel")
    public Result<Order> cancel(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
                                @PathVariable Long id) {
        return Result.ok(userOrderService.cancel(userId, id));
    }

    /**
     * 我的订单（游标分页）。
     *
     * @param status 支持单个（{@code status=2}）或逗号分隔多个（{@code status=3,4}）。
     *               小程序「进行中」要同时看已接单与派送中，单值表达不了；
     *               让后端一次查完，比前端发两次请求再合并更正确（合并会打乱游标顺序）。
     */
    @GetMapping("/list")
    public Result<CursorPage<Order>> list(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
                                          @RequestParam(required = false) String status,
                                          @RequestParam(required = false) String cursor,
                                          @RequestParam(required = false) Integer size) {
        java.util.List<Integer> statuses = parseStatusList(status);
        return Result.ok(userOrderService.list(userId, statuses, cursor, size));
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
                throw new com.yunshan.common.exception.BusinessException(
                        com.yunshan.common.result.ErrorCode.PARAM_ERROR, "订单状态参数不合法");
            }
        }
        return list;
    }

    @GetMapping("/{id}")
    public Result<Map<String, Object>> detail(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
                                              @PathVariable Long id) {
        return Result.ok(userOrderService.detail(userId, id));
    }
}
