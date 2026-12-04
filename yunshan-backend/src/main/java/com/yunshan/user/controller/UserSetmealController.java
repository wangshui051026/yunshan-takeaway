package com.yunshan.user.controller;

import com.yunshan.common.result.Result;
import com.yunshan.user.service.SetmealQueryService;
import com.yunshan.user.vo.SetmealVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 顾客端套餐浏览（U-03 延伸）：只读。
 *
 * <p>菜单走 {@code /api/user/dish/menu}（菜品与套餐同一个数组，分类顺序由 sort 统一决定），
 * 这里只提供详情。曾经想过再给一个 {@code /setmeal/menu}，但那是把排序规则复制一份。
 */
@RestController
@RequestMapping("/api/user/setmeal")
public class UserSetmealController {

    private final SetmealQueryService setmealQueryService;

    public UserSetmealController(SetmealQueryService setmealQueryService) {
        this.setmealQueryService = setmealQueryService;
    }

    @GetMapping("/{id}")
    public Result<SetmealVO> detail(@PathVariable Long id) {
        return Result.ok(setmealQueryService.detail(id));
    }
}
