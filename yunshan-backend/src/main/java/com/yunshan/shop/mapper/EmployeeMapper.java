package com.yunshan.shop.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yunshan.shop.entity.Employee;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface EmployeeMapper extends BaseMapper<Employee> {
}
