package com.yunshan.user.controller;

import com.yunshan.common.result.Result;
import com.yunshan.mock.MockLocationComponent;
import com.yunshan.user.service.DishQueryService;
import com.yunshan.user.vo.DishVO;
import com.yunshan.user.vo.MenuCategoryVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 顾客端菜品浏览（U-02 / U-03）：只读，写权限在 shop 模块。
 */
@RestController
@RequestMapping("/api/user/dish")
public class UserDishController {

    private final DishQueryService dishQueryService;
    private final MockLocationComponent mockLocationComponent;

    public UserDishController(DishQueryService dishQueryService, MockLocationComponent mockLocationComponent) {
        this.dishQueryService = dishQueryService;
        this.mockLocationComponent = mockLocationComponent;
    }

    @GetMapping("/menu")
    public Result<List<MenuCategoryVO>> menu() {
        return Result.ok(dishQueryService.menu());
    }

    @GetMapping("/{id}")
    public Result<DishVO> detail(@PathVariable Long id) {
        return Result.ok(dishQueryService.detail(id));
    }

    @GetMapping("/shop-location")
    public Result<Map<String, Object>> shopLocation() {
        return Result.ok(mockLocationComponent.current());
    }
}
