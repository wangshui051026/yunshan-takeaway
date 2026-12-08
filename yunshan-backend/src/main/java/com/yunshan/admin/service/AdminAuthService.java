package com.yunshan.admin.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.yunshan.admin.dto.AdminLoginDTO;
import com.yunshan.admin.entity.Admin;
import com.yunshan.admin.mapper.AdminMapper;
import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.common.vo.LoginVO;
import com.yunshan.security.Audience;
import com.yunshan.security.JwtTokenProvider;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * 后台登录：BCrypt 校验，签发 admin 受众令牌（与 user / shop 密钥互不通用）。
 */
@Service
public class AdminAuthService {

    private final AdminMapper adminMapper;
    private final BCryptPasswordEncoder passwordEncoder;
    private final JwtTokenProvider jwtTokenProvider;
    private final OperationLogService operationLogService;

    public AdminAuthService(AdminMapper adminMapper, BCryptPasswordEncoder passwordEncoder,
                            JwtTokenProvider jwtTokenProvider, OperationLogService operationLogService) {
        this.adminMapper = adminMapper;
        this.passwordEncoder = passwordEncoder;
        this.jwtTokenProvider = jwtTokenProvider;
        this.operationLogService = operationLogService;
    }

    public LoginVO login(AdminLoginDTO dto) {
        Admin admin = adminMapper.selectOne(
                new LambdaQueryWrapper<Admin>().eq(Admin::getUsername, dto.getUsername()));
        // 账号不存在与密码错误合并提示，避免账号枚举
        if (admin == null || !passwordEncoder.matches(dto.getPassword(), admin.getPassword())) {
            // 失败也要留痕：撞库、内鬼都靠这条线索追
            operationLogService.record(admin == null ? null : admin.getId(), "login",
                    "登录失败 username=" + dto.getUsername(), false);
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "用户名或密码错误");
        }
        if (admin.getStatus() != null && admin.getStatus() == 0) {
            operationLogService.record(admin.getId(), "login",
                    "登录失败（账号已停用） username=" + admin.getUsername(), false);
            throw new BusinessException(ErrorCode.FORBIDDEN, "账号已停用");
        }

        // 登录时间单独更新，避免把整个实体回写（并发下会覆盖别人的改动）
        adminMapper.update(null, new LambdaUpdateWrapper<Admin>()
                .eq(Admin::getId, admin.getId())
                .set(Admin::getLastLoginTime, LocalDateTime.now()));

        operationLogService.record(admin.getId(), "login", "后台登录", true);

        String token = jwtTokenProvider.createToken(Audience.ADMIN, admin.getId(), admin.getRole());
        return new LoginVO(token, Audience.ADMIN.getValue(), admin.getId(), admin.getName(),
                720, admin.getRole());
    }
}
