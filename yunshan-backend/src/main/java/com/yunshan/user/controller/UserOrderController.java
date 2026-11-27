package com.yunshan.user.controller;

import com.yunshan.common.interceptor.AuthInterceptor;
import com.yunshan.common.result.Result;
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

    @GetMapping("/list")
    public Result<List<Order>> list(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
                                    @RequestParam(required = false) Integer status) {
        return Result.ok(userOrderService.list(userId, status));
    }

    @GetMapping("/{id}")
    public Result<Map<String, Object>> detail(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
                                              @PathVariable Long id) {
        return Result.ok(userOrderService.detail(userId, id));
    }
}
