package com.yunshan.admin.controller;

import com.yunshan.common.result.Result;
import com.yunshan.shop.service.CategoryService;
import com.yunshan.shop.service.DishManageService;
import com.yunshan.shop.vo.ShopCategoryVO;
import com.yunshan.shop.vo.ShopDishVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 后台菜品审核（W4）：只读。
 *
 * <p>后台看全店菜品与上下架状态，用来发现「停售了却还在卖」「价格明显异常」这类问题；
 * <b>不提供改价与上下架</b>——菜品的写权限归商家端独占（N-D04），
 * 后台一旦能改，商家就会怀疑自己的菜单为什么自己变了。
 */
@RestController
@RequestMapping("/api/admin/dish")
public class AdminDishController {

    private final DishManageService dishManageService;
    private final CategoryService categoryService;

    public AdminDishController(DishManageService dishManageService, CategoryService categoryService) {
        this.dishManageService = dishManageService;
        this.categoryService = categoryService;
    }

    @GetMapping("/list")
    public Result<List<ShopDishVO>> list(@RequestParam(required = false) String keyword,
                                         @RequestParam(required = false) Long categoryId) {
        return Result.ok(dishManageService.list(keyword, categoryId));
    }

    /** 分类选项单独给：后台令牌打不了 /api/shop/** （受众不同，一律 401）。 */
    @GetMapping("/categories")
    public Result<List<ShopCategoryVO>> categories() {
        return Result.ok(categoryService.list(1));
    }
}
