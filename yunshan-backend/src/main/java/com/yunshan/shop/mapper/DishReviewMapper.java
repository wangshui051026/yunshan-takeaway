package com.yunshan.shop.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yunshan.shop.entity.DishReview;
import com.yunshan.user.dto.DishRatingDTO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface DishReviewMapper extends BaseMapper<DishReview> {

    /**
     * 一次性拿到所有菜品的评分汇总，避免菜单页按菜品逐条查（N+1）。
     */
    @Select("SELECT dish_id AS dishId, ROUND(AVG(rating), 1) AS rating, COUNT(*) AS reviewCount "
            + "FROM dish_review GROUP BY dish_id")
    List<DishRatingDTO> selectRatingSummary();
}
