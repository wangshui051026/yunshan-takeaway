package com.yunshan.shop.vo;

import com.yunshan.user.vo.FlavorGroupVO;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 商家端菜品视图：在菜品本体上加「分类名 / 口味 / 销量 / 在途订单数」。
 *
 * <p>销量与在途单数只给商家看，顾客端菜单不返回（那是两种不同的口径，
 * 混在一个 VO 里迟早被前端误用）。
 */
@Data
public class ShopDishVO {

    private Long id;
    private String name;
    private Long categoryId;
    private String categoryName;
    private BigDecimal price;
    private String image;
    private String description;
    private Integer status;
    private Integer sort;
    private LocalDateTime updateTime;

    /** 口味分组；空数组表示无需选规格 */
    private List<FlavorGroupVO> flavors;

    /** 累计销量（已支付及之后的状态才算） */
    private Integer soldCount;

    /** 进行中订单里出现的次数：删除前的拦路条件 */
    private Integer activeOrders;
}
