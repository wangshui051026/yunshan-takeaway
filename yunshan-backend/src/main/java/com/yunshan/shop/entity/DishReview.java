package com.yunshan.shop.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 菜品评价（第 16 张表，N-D06）。
 *
 * <p>{@code orderId} 是 W5 加的：没有它就无法回答「这条评价来自哪一单」，
 * 也做不到「同一单同一道菜只能评一次」。种子里的历史评价该列为 NULL ——
 * MySQL 唯一索引不约束 NULL，所以老数据不受影响，只有真实写评被锁住。
 */
@Data
@TableName("dish_review")
public class DishReview {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long orderId;
    private Long dishId;
    private Long userId;
    private String nickname;
    private Integer rating;
    private String content;
    private LocalDateTime createTime;
}
