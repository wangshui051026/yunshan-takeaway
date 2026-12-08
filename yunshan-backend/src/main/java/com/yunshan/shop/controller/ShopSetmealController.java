package com.yunshan.shop.controller;

import com.yunshan.common.result.Result;
import com.yunshan.shop.dto.SetmealDTO;
import com.yunshan.shop.service.SetmealManageService;
import com.yunshan.shop.vo.ShopSetmealVO;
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
 * 商家端套餐管理（W5）：CRUD + 上下架。
 *
 * <p>与 {@code /api/shop/dish} 平级、不复用同一个控制器：菜品和套餐的入参形状不同
 * （套餐没有口味、但有内含菜品），塞进一个 DTO 会得到一堆互斥的可空字段。
 */
@RestController
@RequestMapping("/api/shop/setmeal")
public class ShopSetmealController {

    private final SetmealManageService setmealManageService;

    public ShopSetmealController(SetmealManageService setmealManageService) {
        this.setmealManageService = setmealManageService;
    }

    @GetMapping("/list")
    public Result<List<ShopSetmealVO>> list(@RequestParam(required = false) String keyword,
                                            @RequestParam(required = false) Long categoryId) {
        return Result.ok(setmealManageService.list(keyword, categoryId));
    }

    @GetMapping("/{id}")
    public Result<ShopSetmealVO> detail(@PathVariable Long id) {
        return Result.ok(setmealManageService.detail(id));
    }

    @PostMapping
    public Result<ShopSetmealVO> create(@Valid @RequestBody SetmealDTO dto) {
        return Result.ok(setmealManageService.create(dto));
    }

    @PutMapping("/{id}")
    public Result<ShopSetmealVO> update(@PathVariable Long id, @Valid @RequestBody SetmealDTO dto) {
        return Result.ok(setmealManageService.update(id, dto));
    }

    /** 单独的上/下架动作：编辑页误操作不会把停售的套餐重新放出去。 */
    @PostMapping("/{id}/status")
    public Result<ShopSetmealVO> setStatus(@PathVariable Long id, @RequestParam Integer value) {
        return Result.ok(setmealManageService.setStatus(id, value));
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        setmealManageService.delete(id);
        return Result.ok(null);
    }
}
