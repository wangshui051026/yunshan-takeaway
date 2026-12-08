package com.yunshan.user.controller;

import com.yunshan.common.interceptor.AuthInterceptor;
import com.yunshan.common.result.Result;
import com.yunshan.user.dto.CartAddDTO;
import com.yunshan.user.dto.CartNumberDTO;
import com.yunshan.user.entity.ShoppingCart;
import com.yunshan.user.service.CartService;
import com.yunshan.user.vo.CartVO;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;

/**
 * 购物车（U-04）。
 */
@RestController
@RequestMapping("/api/user/cart")
public class UserCartController {

    private final CartService cartService;

    public UserCartController(CartService cartService) {
        this.cartService = cartService;
    }

    @PostMapping("/add")
    public Result<ShoppingCart> add(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
                                    @Valid @RequestBody CartAddDTO dto) {
        return Result.ok(cartService.add(userId, dto));
    }

    @GetMapping("/list")
    public Result<CartVO> list(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId) {
        return Result.ok(cartService.list(userId));
    }

    /** 加减号：直接设定数量，<=0 删除该行。 */
    @PostMapping("/number")
    public Result<ShoppingCart> updateNumber(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
                                             @Valid @RequestBody CartNumberDTO dto) {
        return Result.ok(cartService.updateNumber(userId, dto.getCartId(), dto.getNumber()));
    }

    @DeleteMapping("/{id}")
    public Result<Void> remove(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
                              @PathVariable Long id) {
        cartService.remove(userId, id);
        return Result.ok();
    }

    @DeleteMapping("/clear")
    public Result<Integer> clear(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId) {
        return Result.ok(cartService.clear(userId));
    }
}
