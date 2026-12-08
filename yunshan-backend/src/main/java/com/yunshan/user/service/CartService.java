package com.yunshan.user.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.common.util.MoneyUtils;
import com.yunshan.shop.entity.Dish;
import com.yunshan.shop.entity.Setmeal;
import com.yunshan.shop.mapper.DishMapper;
import com.yunshan.shop.mapper.SetmealMapper;
import com.yunshan.shop.service.FlavorService;
import com.yunshan.user.dto.CartAddDTO;
import com.yunshan.user.entity.ShoppingCart;
import com.yunshan.user.mapper.ShoppingCartMapper;
import com.yunshan.user.vo.CartVO;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;

/**
 * 购物车：同菜品同口味（或同套餐）合并数量，金额由服务端按现价重算。
 *
 * <p>合并键是这一层最容易出错的地方，两条规则记牢：
 * <ul>
 *   <li><b>菜品</b>：按 dish_id + flavor 合并 —— 微辣和重辣是两行；</li>
 *   <li><b>套餐</b>：只按 setmeal_id 合并 —— 套餐没有口味，flavor 恒为 null。</li>
 * </ul>
 * 少了 type 判断会出现「同套餐加两次变两行」，顾客结账时看到两份同样的东西。
 */
@Service
public class CartService {

    private final ShoppingCartMapper shoppingCartMapper;
    private final DishMapper dishMapper;
    private final SetmealMapper setmealMapper;
    private final FlavorService flavorService;

    public CartService(ShoppingCartMapper shoppingCartMapper, DishMapper dishMapper,
                       SetmealMapper setmealMapper, FlavorService flavorService) {
        this.shoppingCartMapper = shoppingCartMapper;
        this.dishMapper = dishMapper;
        this.setmealMapper = setmealMapper;
        this.flavorService = flavorService;
    }

    public ShoppingCart add(Long userId, CartAddDTO dto) {
        boolean isDish = dto.getDishId() != null;
        boolean isSetmeal = dto.getSetmealId() != null;
        if (isDish == isSetmeal) {
            // 两个都传或都不传：说不清顾客要加什么，宁可拒绝也不要猜
            throw new BusinessException(ErrorCode.PARAM_ERROR, "请指定要加的菜品或套餐");
        }
        int number = dto.getNumber() == null ? 1 : dto.getNumber();
        if (number < 1) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "数量至少为 1");
        }
        return isDish ? addDish(userId, dto, number) : addSetmeal(userId, dto, number);
    }

    private ShoppingCart addDish(Long userId, CartAddDTO dto, int number) {
        Dish dish = dishMapper.selectById(dto.getDishId());
        if (dish == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "菜品不存在");
        }
        if (dish.getStatus() == null || dish.getStatus() != 1) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "菜品「" + dish.getName() + "」已停售");
        }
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

    /** 套餐：合并键只有 setmeal_id，flavor 固定 null。 */
    private ShoppingCart addSetmeal(Long userId, CartAddDTO dto, int number) {
        Setmeal setmeal = setmealMapper.selectById(dto.getSetmealId());
        if (setmeal == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "套餐不存在");
        }
        if (setmeal.getStatus() == null || setmeal.getStatus() != 1) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "套餐「" + setmeal.getName() + "」已停售");
        }

        ShoppingCart existing = shoppingCartMapper.selectOne(new LambdaQueryWrapper<ShoppingCart>()
                .eq(ShoppingCart::getUserId, userId)
                .eq(ShoppingCart::getSetmealId, setmeal.getId()));
        if (existing != null) {
            int total = existing.getNumber() + number;
            existing.setNumber(total);
            existing.setAmount(MoneyUtils.multiply(setmeal.getPrice(), total));
            shoppingCartMapper.updateById(existing);
            return existing;
        }

        ShoppingCart cart = new ShoppingCart();
        cart.setUserId(userId);
        cart.setSetmealId(setmeal.getId());
        cart.setName(setmeal.getName());
        cart.setImage(setmeal.getImage());
        cart.setFlavor(null);
        cart.setNumber(number);
        cart.setAmount(MoneyUtils.multiply(setmeal.getPrice(), number));
        shoppingCartMapper.insert(cart);
        return cart;
    }

    /**
     * 直接设置某一行数量；数量 &lt;= 0 等价于删除。
     * 金额按现价重算（菜品用 dish.price，套餐用 setmeal.price），不信任前端传的金额。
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
        cart.setNumber(number);
        cart.setAmount(MoneyUtils.multiply(unitPriceOf(cart), number));
        shoppingCartMapper.updateById(cart);
        return cart;
    }

    /**
     * 取这一行的现价。
     * <p>套餐行先按 setmeal_id 找，找不到才回落到 dish_id —— 顺序不能反：
     * 如果先按 dish_id 判空，套餐行会拿到 0 元，购物车合计直接少一截。
     */
    private BigDecimal unitPriceOf(ShoppingCart cart) {
        if (cart.getSetmealId() != null) {
            Setmeal setmeal = setmealMapper.selectById(cart.getSetmealId());
            return setmeal == null ? MoneyUtils.zero() : setmeal.getPrice();
        }
        Dish dish = cart.getDishId() == null ? null : dishMapper.selectById(cart.getDishId());
        return dish == null ? MoneyUtils.zero() : dish.getPrice();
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
