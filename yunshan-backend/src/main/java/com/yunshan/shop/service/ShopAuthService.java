package com.yunshan.shop.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.common.vo.LoginVO;
import com.yunshan.security.Audience;
import com.yunshan.security.JwtTokenProvider;
import com.yunshan.shop.dto.ShopLoginDTO;
import com.yunshan.shop.entity.Employee;
import com.yunshan.shop.mapper.EmployeeMapper;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * 商家端登录：BCrypt 校验，签发 shop 受众令牌。
 */
@Service
public class ShopAuthService {

    private final EmployeeMapper employeeMapper;
    private final BCryptPasswordEncoder passwordEncoder;
    private final JwtTokenProvider jwtTokenProvider;

    public ShopAuthService(EmployeeMapper employeeMapper, BCryptPasswordEncoder passwordEncoder,
                           JwtTokenProvider jwtTokenProvider) {
        this.employeeMapper = employeeMapper;
        this.passwordEncoder = passwordEncoder;
        this.jwtTokenProvider = jwtTokenProvider;
    }

    public LoginVO login(ShopLoginDTO dto) {
        Employee employee = employeeMapper.selectOne(
                new LambdaQueryWrapper<Employee>().eq(Employee::getUsername, dto.getUsername()));
        if (employee == null || !passwordEncoder.matches(dto.getPassword(), employee.getPassword())) {
            // 用户名与密码错误合并提示，避免账号枚举
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "用户名或密码错误");
        }
        if (employee.getStatus() != null && employee.getStatus() == 0) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "账号已停用");
        }

        String token = jwtTokenProvider.createToken(Audience.SHOP, employee.getId(), 0);
        return new LoginVO(token, Audience.SHOP.getValue(), employee.getId(), employee.getName(), 720, null);
    }
}
