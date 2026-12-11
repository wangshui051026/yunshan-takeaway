package com.yunshan.engage.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yunshan.engage.entity.UserBrowseHistory;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

/**
 * 浏览历史读写。
 *
 * <p>核心只有一条自定义 SQL：{@link #touchViewTime}。
 * 记录浏览的动作是「先试着把时间刷成现在，影响 0 行说明这条还没有，再 insert」。
 *
 * <p><b>为什么不直接 insert on duplicate key update</b>：
 * MyBatis-Plus 的 {@code insert} 生成静态 INSERT，绕不进去；写一条手写 upsert
 * 又要重复列名。而「先 update 后 insert」的窗口是安全的：
 * 两个人同时首次浏览同一个菜，都 update 到 0 行，都去 insert，
 * 第二个会被 {@code uk_browse} 拦住抛 DuplicateKeyException，catch 后再 update 一次即可。
 */
@Mapper
public interface UserBrowseHistoryMapper extends BaseMapper<UserBrowseHistory> {

    /**
     * 把已存在记录的浏览时间刷成当前时间。
     *
     * @return 1 表示记录已存在并已刷新；0 表示还没有这条，调用方应该去 insert
     */
    @Update("UPDATE user_browse_history SET view_time = NOW() "
            + "WHERE user_id = #{userId} AND target_type = #{targetType} AND target_id = #{targetId}")
    int touchViewTime(@Param("userId") Long userId,
                      @Param("targetType") Integer targetType,
                      @Param("targetId") Long targetId);
}
