package com.yunshan.stock.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yunshan.stock.entity.StockSoldoutRecord;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.util.List;

/**
 * 沽清操作记录。纯日志表，写入只有 insert 一种（继承自 BaseMapper），没有改和读-改-写。
 *
 * <p>没有 {@code update} 方法是有意的：操作记录一旦写下就不该被修改。
 * 只写不改的表才是可信的证据。
 */
@Mapper
public interface StockSoldoutRecordMapper extends BaseMapper<StockSoldoutRecord> {

    /**
     * 某天某道菜的最近一条操作记录。
     *
     * <p>用途是给「恢复售卖」找一个可追溯的起点：恢复时想知道上一次是几点几分
     * 谁关的，可以把它写进日志备注里方便对账。
     */
    @Select("SELECT * FROM stock_soldout_record "
            + "WHERE dish_id = #{dishId} AND stock_date = #{date} "
            + "ORDER BY id DESC LIMIT 1")
    StockSoldoutRecord selectLatest(@Param("dishId") Long dishId, @Param("date") LocalDate date);

    /** 某天某道菜的操作次数（测试断言与排障用：一天沽清三次应该有三条）。 */
    @Select("SELECT COUNT(*) FROM stock_soldout_record "
            + "WHERE dish_id = #{dishId} AND stock_date = #{date}")
    int countByDishAndDate(@Param("dishId") Long dishId, @Param("date") LocalDate date);

    /** 某天所有操作记录（不带菜品名，给需要纯记录的调用方用）。 */
    @Select("SELECT * FROM stock_soldout_record WHERE stock_date = #{date} ORDER BY id DESC")
    List<StockSoldoutRecord> selectByDate(@Param("date") LocalDate date);
}
