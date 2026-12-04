package com.yunshan.admin.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yunshan.admin.entity.OperationLog;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 操作日志查询。
 *
 * <p>手写 LIMIT 而不是引分页插件：全项目只有这一处需要分页，
 * 为一个列表装一个拦截器不划算，也容易和逻辑删除的 SQL 改写互相影响。
 *
 * <p>W6：多一个 {@code source} 条件（admin / shop / null），
 * 后台运维要能只看商家写过什么。
 */
@Mapper
public interface OperationLogMapper extends BaseMapper<OperationLog> {

    @Select("<script>"
            + "SELECT * FROM operation_log WHERE 1 = 1 "
            + "<if test='source != null and source != \"\"'>AND source = #{source} </if>"
            + "<if test='module != null and module != \"\"'>AND module = #{module} </if>"
            + "<if test='keyword != null and keyword != \"\"'>"
            + "AND (operation LIKE CONCAT('%', #{keyword}, '%') "
            + "OR admin_name LIKE CONCAT('%', #{keyword}, '%') "
            // 审计时最常搜的是「我改了哪道菜」，而菜名只在 params 里
            + "OR params LIKE CONCAT('%', #{keyword}, '%')) </if>"
            + "ORDER BY id DESC LIMIT #{offset}, #{size}"
            + "</script>")
    List<OperationLog> page(@Param("module") String module,
                            @Param("keyword") String keyword,
                            @Param("source") String source,
                            @Param("offset") int offset,
                            @Param("size") int size);

    @Select("<script>"
            + "SELECT COUNT(*) FROM operation_log WHERE 1 = 1 "
            + "<if test='source != null and source != \"\"'>AND source = #{source} </if>"
            + "<if test='module != null and module != \"\"'>AND module = #{module} </if>"
            + "<if test='keyword != null and keyword != \"\"'>"
            + "AND (operation LIKE CONCAT('%', #{keyword}, '%') "
            + "OR admin_name LIKE CONCAT('%', #{keyword}, '%') "
            + "OR params LIKE CONCAT('%', #{keyword}, '%')) </if>"
            + "</script>")
    long count(@Param("module") String module,
               @Param("keyword") String keyword,
               @Param("source") String source);

    /** 看板用：最近 24 小时的条数（成功 / 失败合计）。 */
    @Select("SELECT COUNT(*) FROM operation_log WHERE create_time >= DATE_SUB(NOW(), INTERVAL 1 DAY)")
    long countLastDay();
}
