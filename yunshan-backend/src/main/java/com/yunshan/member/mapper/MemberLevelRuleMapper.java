package com.yunshan.member.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yunshan.member.entity.MemberLevelRule;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 等级规则读写。规则只有 5 行，全部走主键/唯一索引，不需要缓存也不需要分页。
 */
@Mapper
public interface MemberLevelRuleMapper extends BaseMapper<MemberLevelRule> {

    /** 按等级升序（1 青铜 → 5 钻石），前端直接遍历就能画进度条。 */
    @Select("SELECT * FROM member_level_rule ORDER BY level ASC")
    List<MemberLevelRule> selectAllOrderByLevel();

    /** 表里现有多少档，用来判断要不要初始化默认规则。 */
    @Select("SELECT COUNT(*) FROM member_level_rule")
    long countRules();

    /** 按等级取一档。 */
    @Select("SELECT * FROM member_level_rule WHERE level = #{level}")
    MemberLevelRule selectByLevel(@Param("level") int level);
}
