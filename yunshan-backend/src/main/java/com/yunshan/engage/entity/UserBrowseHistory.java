package com.yunshan.engage.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 浏览历史：顾客看过哪些菜品/套餐，用来做「最近浏览」和推荐入口。
 *
 * <p><b>同一目标只留一条</b>：反复点开同一个菜不该刷出 10 条记录，
 * 否则「最近浏览」会被一个菜占满。靠 {@code uk_browse(user_id, target_type, target_id)}
 * 保证，写法是「先 update view_time，影响 0 行再 insert」——
 * 注意这里和收藏的写法不同：收藏只要存在就算成功，浏览要<b>刷新时间</b>，
 * 所以必须先 update 再 insert，不能纯靠 catch 唯一键冲突（那样时间就刷不新了）。
 */
@Data
@TableName("user_browse_history")
public class UserBrowseHistory {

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

    /** 最近一次浏览时间；每次重复浏览都会被刷新。 */
    private LocalDateTime viewTime;
}
