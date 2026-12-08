package com.yunshan.security;

import com.yunshan.common.result.ErrorCode;
import com.yunshan.common.exception.BusinessException;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;

/**
 * JWT 令牌签发与校验骨架（W0 只定契约，W1 接入拦截器）。
 *
 * <p>三端各用独立密钥：user / shop / admin 的令牌互相不可用，杜绝跨端越权。
 */
@Component
public class JwtTokenProvider {

    private static final String CLAIM_AUD = "aud";
    private static final String CLAIM_ROLE = "role";

    private final String userSecret;
    private final String shopSecret;
    private final String adminSecret;
    private final long expireMillis;

    public JwtTokenProvider(@Value("${yunshan.jwt.user-secret}") String userSecret,
                            @Value("${yunshan.jwt.shop-secret}") String shopSecret,
                            @Value("${yunshan.jwt.admin-secret}") String adminSecret,
                            @Value("${yunshan.jwt.expire-minutes:720}") long expireMinutes) {
        this.userSecret = userSecret;
        this.shopSecret = shopSecret;
        this.adminSecret = adminSecret;
        this.expireMillis = expireMinutes * 60L * 1000L;
    }

    public String createToken(Audience audience, Long subjectId, Integer role) {
        Date now = new Date();
        Date expiration = new Date(now.getTime() + expireMillis);
        return Jwts.builder()
                .setSubject(String.valueOf(subjectId))
                .claim(CLAIM_AUD, audience.getValue())
                .claim(CLAIM_ROLE, role)
                .setIssuedAt(now)
                .setExpiration(expiration)
                .signWith(SignatureAlgorithm.HS256, secretOf(audience))
                .compact();
    }

    /**
     * 解析并校验令牌：签名、过期、audience 三者全过才返回 claims。
     *
     * @throws BusinessException 401 令牌无效 / 已过期 / 跨端使用
     */
    public Claims parse(String token, Audience expected) {
        try {
            Claims claims = Jwts.parser()
                    .setSigningKey(secretOf(expected))
                    .parseClaimsJws(token)
                    .getBody();
            String aud = claims.get(CLAIM_AUD, String.class);
            if (!expected.getValue().equals(aud)) {
                throw new BusinessException(ErrorCode.UNAUTHORIZED, "令牌端类型不匹配");
            }
            return claims;
        } catch (ExpiredJwtException e) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "登录已过期，请重新登录");
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "登录状态无效");
        }
    }

    public Long subjectIdOf(Claims claims) {
        return Long.valueOf(claims.getSubject());
    }

    public Integer roleOf(Claims claims) {
        return claims.get(CLAIM_ROLE, Integer.class);
    }

    /** 便于拦截器统一取 header 中的令牌。 */
    public Map<String, Object> describe(Audience audience) {
        Map<String, Object> info = new HashMap<>();
        info.put("audience", audience.getValue());
        info.put("expireMinutes", expireMillis / 60000);
        return info;
    }

    private byte[] secretOf(Audience audience) {
        switch (audience) {
            case USER:
                return userSecret.getBytes(StandardCharsets.UTF_8);
            case SHOP:
                return shopSecret.getBytes(StandardCharsets.UTF_8);
            case ADMIN:
                return adminSecret.getBytes(StandardCharsets.UTF_8);
            default:
                throw new IllegalArgumentException("未配置受众密钥: " + audience);
        }
    }
}
