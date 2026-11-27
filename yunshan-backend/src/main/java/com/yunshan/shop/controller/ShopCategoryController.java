package com.yunshan.shop.controller;

import com.yunshan.common.result.Result;
import com.yunshan.shop.dto.CategoryDTO;
import com.yunshan.shop.service.CategoryService;
import com.yunshan.shop.vo.ShopCategoryVO;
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
 * 商家端分类管理（M-06）。
 */
@RestController
@RequestMapping("/api/shop/category")
public class ShopCategoryController {

    private final CategoryService categoryService;

    public ShopCategoryController(CategoryService categoryService) {
        this.categoryService = categoryService;
    }

    @GetMapping("/list")
    public Result<List<ShopCategoryVO>> list(@RequestParam(required = false) Integer type) {
        return Result.ok(categoryService.list(type));
    }

    @PostMapping
    public Result<ShopCategoryVO> create(@Valid @RequestBody CategoryDTO dto,
                                         @RequestParam(required = false, defaultValue = "1") Integer type) {
        return Result.ok(categoryService.create(dto, type));
    }

    @PutMapping("/{id}")
    public Result<ShopCategoryVO> update(@PathVariable Long id, @Valid @RequestBody CategoryDTO dto) {
        return Result.ok(categoryService.update(id, dto));
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        categoryService.delete(id);
        return Result.ok(null);
    }
}
