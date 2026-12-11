package com.yunshan.engage.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yunshan.engage.entity.UserFavorite;
import org.apache.ibatis.annotations.Mapper;

/**
 * 收藏读写。
 *
 * <p>这里刻意<b>不写任何自定义 SQL</b>：收藏的全部操作都是
 * insert / delete / selectList，重复收藏靠 {@code uk_fav} 唯一索引兜底。
 * 没有「先查再插」的需求，也就没有对应的 SQL 需要封装。
 */
@Mapper
public interface UserFavoriteMapper extends BaseMapper<UserFavorite> {
}
