package com.yunshan.user.vo;

import com.yunshan.user.entity.ShoppingCart;
import lombok.Data;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * 购物车视图：条目 + 合计金额与件数（均为服务端计算）。
 */
@Data
public class CartVO {

    private List<ShoppingCart> items = new ArrayList<>();
    private BigDecimal totalAmount;
    private int totalNumber;
}
