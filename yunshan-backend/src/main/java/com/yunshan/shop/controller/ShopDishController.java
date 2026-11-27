package com.yunshan.shop.controller;

import com.yunshan.common.result.Result;
import com.yunshan.shop.dto.DishDTO;
import com.yunshan.shop.service.DishManageService;
import com.yunshan.shop.vo.ShopDishVO;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;
import java.util.List;

/**
 * 商家端菜品管理（M-05）：CRUD + 上下架。
 */
@RestController
@RequestMapping("/api/shop/dish")
public class ShopDishController {

    private final DishManageService dishManageService;

    public ShopDishController(DishManageService dishManageService) {
        this.dishManageService = dishManageService;
    }

    @GetMapping("/list")
    public Result<List<ShopDishVO>> list(@RequestParam(required = false) String keyword,
                                         @RequestParam(required = false) Long categoryId) {
        return Result.ok(dishManageService.list(keyword, categoryId));
    }

    @GetMapping("/{id}")
    public Result<ShopDishVO> detail(@PathVariable Long id) {
        return Result.ok(dishManageService.detail(id));
    }

    @PostMapping
    public Result<ShopDishVO> create(@Valid @RequestBody DishDTO dto) {
        return Result.ok(dishManageService.create(dto));
    }

    @PutMapping("/{id}")
    public Result<ShopDishVO> update(@PathVariable Long id, @Valid @RequestBody DishDTO dto) {
        return Result.ok(dishManageService.update(id, dto));
    }

    /** 单独的上/下架动作：编辑页误操作不会把停售的菜重新放出来。 */
    @PostMapping("/{id}/status")
    public Result<ShopDishVO> setStatus(@PathVariable Long id, @RequestParam Integer value) {
        return Result.ok(dishManageService.setStatus(id, value));
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        dishManageService.delete(id);
        return Result.ok(null);
    }
}
