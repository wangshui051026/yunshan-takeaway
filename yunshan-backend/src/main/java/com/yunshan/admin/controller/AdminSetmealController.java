package com.yunshan.admin.controller;

import com.yunshan.common.result.Result;
import com.yunshan.shop.service.CategoryService;
import com.yunshan.shop.service.SetmealManageService;
import com.yunshan.shop.vo.ShopCategoryVO;
import com.yunshan.shop.vo.ShopSetmealVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 后台套餐审核（W5）：<b>只读</b>。
 *
 * <p>沿用 N-D04 的取舍 —— 套餐的写权限归商家端独占，后台不提供新增/改价/上下架。
 * 后台的价值是「发现问题」：套餐价定得比单点还便宜（亏本卖）、某个套餐一直没人点、
 * 套餐里还有已停售的菜。
 *
 * <p>没有 {@code POST} / {@code PUT} / {@code DELETE}：AdminDishReviewTest 里那条
 * 「后台没有写接口」的断言要用同样的方式锁住套餐。
 */
@RestController
@RequestMapping("/api/admin/setmeal")
public class AdminSetmealController {

    private final SetmealManageService setmealManageService;
    private final CategoryService categoryService;

    public AdminSetmealController(SetmealManageService setmealManageService,
                                  CategoryService categoryService) {
        this.setmealManageService = setmealManageService;
        this.categoryService = categoryService;
    }

    @GetMapping("/list")
    public Result<List<ShopSetmealVO>> list(@RequestParam(required = false) String keyword,
                                            @RequestParam(required = false) Long categoryId) {
        return Result.ok(setmealManageService.list(keyword, categoryId));
    }

    /** 套餐分类选项（type=2）：后台令牌打不了 /api/shop/**，所以单独给一份。 */
    @GetMapping("/categories")
    public Result<List<ShopCategoryVO>> categories() {
        return Result.ok(categoryService.list(2));
    }
}
