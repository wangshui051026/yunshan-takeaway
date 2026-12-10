package com.yunshan.engage.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 收藏：顾客把菜品或套餐标记下来，方便下次直接找到。
 *
 * <p>只有 4 列（user_id / target_type / target_id / create_time），
 * 但 {@code uk_fav(user_id, target_type, target_id)} 是这张表最重要的东西：
 * <b>重复收藏的去重完全靠它</b>。业务层直接 insert，撞唯一键就当成功，
 * 不做「先 select 再 insert」——那中间有并发窗口，双击一下就会插两行。
 *
 * <p>不存目标名称/价格/图片的冗余列：收藏是「指向」，目标改价必须跟着变。
 * 展示需要的信息在查询时 join 菜品表/套餐表拿（见 FavoriteService.listMine）。
 */
@Data
@TableName("user_favorite")
public class UserFavorite {

    /** 目标类型：菜品。 */
    public static final int TYPE_DISH = 1;
    /** 目标类型：套餐。 */
    public static final int TYPE_SETMEAL = 2;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    /** 1 菜品 2 套餐。 */
    private Integer targetType;

    private Long targetId;

    private LocalDateTime createTime;
}
