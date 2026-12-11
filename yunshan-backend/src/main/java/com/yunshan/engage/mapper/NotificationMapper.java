package com.yunshan.engage.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yunshan.engage.entity.Notification;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * 站内消息读写。
 *
 * <p>两个批量操作写成 SQL 而不是「查出来循环 update」：
 * 「全部已读」在消息多的账号上可能是几百行，一条 UPDATE 解决问题，
 * 也不会因为行数多把事务拖长。
 *
 * <p>两条 SQL 都带 {@code user_id}，这是刻意的：
 * 越权保护必须落在 WHERE 里，不能靠业务层先查再判断（那有并发窗口）。
 */
@Mapper
public interface NotificationMapper extends BaseMapper<Notification> {

    /**
     * 把当前用户所有未读消息标记为已读。
     *
     * @return 受影响行数（本次真正被标记的条数）；0 表示本来就没有未读
     */
    @Update("UPDATE notification SET read_flag = 1 WHERE user_id = #{userId} AND read_flag = 0")
    int markAllRead(@Param("userId") Long userId);

    /**
     * 未读数。
     *
     * <p>这是小程序 tabBar 红点唯一的取数来源 —— 每次切前台都会调，
     * 必须走 {@code idx_notify_user(user_id, read_flag, create_time)} 索引，不能全表扫。
     */
    @Select("SELECT COUNT(*) FROM notification WHERE user_id = #{userId} AND read_flag = 0")
    int countUnread(@Param("userId") Long userId);
}
