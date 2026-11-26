package com.yunshan.user.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.common.vo.LoginVO;
import com.yunshan.mock.MockSmsComponent;
import com.yunshan.security.Audience;
import com.yunshan.security.JwtTokenProvider;
import com.yunshan.user.dto.UserLoginDTO;
import com.yunshan.user.entity.User;
import com.yunshan.user.mapper.UserMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 顾客登录：手机号 + 固定验证码，首次登录自动注册（本地模拟微信授权）。
 */
@Service
public class UserAuthService {

    private final UserMapper userMapper;
    private final MockSmsComponent mockSmsComponent;
    private final JwtTokenProvider jwtTokenProvider;

    public UserAuthService(UserMapper userMapper, MockSmsComponent mockSmsComponent,
                           JwtTokenProvider jwtTokenProvider) {
        this.userMapper = userMapper;
        this.mockSmsComponent = mockSmsComponent;
        this.jwtTokenProvider = jwtTokenProvider;
    }

    @Transactional
    public LoginVO login(UserLoginDTO dto) {
        if (!mockSmsComponent.verify(dto.getPhone(), dto.getCode())) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "验证码不正确");
        }

        User user = userMapper.selectOne(
                new LambdaQueryWrapper<User>().eq(User::getPhone, dto.getPhone()));
        if (user == null) {
            user = new User();
            user.setPhone(dto.getPhone());
            user.setNickname("食客" + dto.getPhone().substring(dto.getPhone().length() - 4));
            user.setOpenid("mock_openid_" + dto.getPhone());
            user.setGender(0);
            user.setStatus(1);
            user.setDeleted(0);
            userMapper.insert(user);
        }
        if (user.getStatus() != null && user.getStatus() == 0) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "账号已停用，请联系客服");
        }

        String token = jwtTokenProvider.createToken(Audience.USER, user.getId(), 0);
        return new LoginVO(token, Audience.USER.getValue(), user.getId(), user.getNickname(), 720, null);
    }
}
