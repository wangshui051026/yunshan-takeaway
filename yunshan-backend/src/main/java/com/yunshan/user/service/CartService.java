package com.yunshan.user.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.common.util.MoneyUtils;
import com.yunshan.shop.entity.Dish;
import com.yunshan.shop.mapper.DishMapper;
import com.yunshan.shop.service.FlavorService;
import com.yunshan.user.dto.CartAddDTO;
import com.yunshan.user.entity.ShoppingCart;
import com.yunshan.user.mapper.ShoppingCartMapper;
import com.yunshan.user.vo.CartVO;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;

/**
 * 购物车：同菜品同口味合并数量，金额由服务端按菜品现价重算。
 */
@Service
public class CartService {

    private final ShoppingCartMapper shoppingCartMapper;
    private final DishMapper dishMapper;
    private final FlavorService flavorService;

    public CartService(ShoppingCartMapper shoppingCartMapper, DishMapper dishMapper,
                       FlavorService flavorService) {
        this.shoppingCartMapper = shoppingCartMapper;
        this.dishMapper = dishMapper;
        this.flavorService = flavorService;
    }

    public ShoppingCart add(Long userId, CartAddDTO dto) {
        Dish dish = dishMapper.selectById(dto.getDishId());
        if (dish == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "菜品不存在");
        }
        if (dish.getStatus() == null || dish.getStatus() != 1) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "菜品「" + dish.getName() + "」已停售");
        }
        int number = dto.getNumber() == null ? 1 : dto.getNumber();
        // 口味必须落在该菜品的可选集合内，并且同组只能选一项
        String flavor = flavorService.validate(dish.getId(), dto.getFlavor());

        LambdaQueryWrapper<ShoppingCart> query = new LambdaQueryWrapper<ShoppingCart>()
                .eq(ShoppingCart::getUserId, userId)
                .eq(ShoppingCart::getDishId, dto.getDishId());
        if (flavor == null) {
            query.isNull(ShoppingCart::getFlavor);
        } else {
            query.eq(ShoppingCart::getFlavor, flavor);
        }
        ShoppingCart existing = shoppingCartMapper.selectOne(query);

        if (existing != null) {
            int total = existing.getNumber() + number;
            existing.setNumber(total);
            existing.setAmount(MoneyUtils.multiply(dish.getPrice(), total));
            shoppingCartMapper.updateById(existing);
            return existing;
        }

        ShoppingCart cart = new ShoppingCart();
        cart.setUserId(userId);
        cart.setDishId(dish.getId());
        cart.setName(dish.getName());
        cart.setImage(dish.getImage());
        cart.setFlavor(flavor);
        cart.setNumber(number);
        cart.setAmount(MoneyUtils.multiply(dish.getPrice(), number));
        shoppingCartMapper.insert(cart);
        return cart;
    }

    /**
     * 直接设置某一行数量；数量 <= 0 等价于删除。
     * 金额按菜品现价重算，不信任前端传的金额。
     */
    public ShoppingCart updateNumber(Long userId, Long cartId, Integer number) {
        ShoppingCart cart = shoppingCartMapper.selectById(cartId);
        if (cart == null || !cart.getUserId().equals(userId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "购物车条目不存在");
        }
        if (number == null || number <= 0) {
            shoppingCartMapper.deleteById(cartId);
            return null;
        }
        Dish dish = cart.getDishId() == null ? null : dishMapper.selectById(cart.getDishId());
        cart.setNumber(number);
        cart.setAmount(dish == null ? MoneyUtils.zero() : MoneyUtils.multiply(dish.getPrice(), number));
        shoppingCartMapper.updateById(cart);
        return cart;
    }

    public CartVO list(Long userId) {
        List<ShoppingCart> items = shoppingCartMapper.selectList(
                new LambdaQueryWrapper<ShoppingCart>()
                        .eq(ShoppingCart::getUserId, userId)
                        .orderByAsc(ShoppingCart::getId));

        CartVO vo = new CartVO();
        vo.setItems(items);
        BigDecimal total = MoneyUtils.zero();
        int count = 0;
        for (ShoppingCart item : items) {
            total = MoneyUtils.add(total, item.getAmount());
            count += item.getNumber();
        }
        vo.setTotalAmount(total);
        vo.setTotalNumber(count);
        return vo;
    }

    public void remove(Long userId, Long cartId) {
        ShoppingCart cart = shoppingCartMapper.selectById(cartId);
        if (cart == null || !cart.getUserId().equals(userId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "购物车条目不存在");
        }
        shoppingCartMapper.deleteById(cartId);
    }

    public int clear(Long userId) {
        return shoppingCartMapper.delete(
                new LambdaQueryWrapper<ShoppingCart>().eq(ShoppingCart::getUserId, userId));
    }
}
