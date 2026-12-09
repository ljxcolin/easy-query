package com.easyquery.web.util;

import com.easyquery.web.auth.LoginUser;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

/**
 * JWT 工具类（HS256）
 *
 * @author easy-query
 */
@Component
public class JwtUtil {

    private static final Logger logger = LoggerFactory.getLogger(JwtUtil.class);

    /** HS256 要求的最小密钥字节数（32 字节 = 256 位） */
    private static final int MIN_SECRET_BYTES = 32;

    private final SecretKey secretKey;

    private final long expireMillis;

    public JwtUtil(@Value("${easyquery.jwt.secret:}") String secret,
                   @Value("${easyquery.jwt.expire-minutes:10080}") long expireMinutes) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("未配置 JWT 密钥：请通过环境变量 ESQ_JWT_SECRET 注入至少 "
                    + MIN_SECRET_BYTES + " 个字符的密钥");
        }
        byte[] secretBytes = secret.getBytes(StandardCharsets.UTF_8);
        if (secretBytes.length < MIN_SECRET_BYTES) {
            throw new IllegalStateException("JWT 密钥过短：HS256 要求至少 " + MIN_SECRET_BYTES
                    + " 字节，当前 " + secretBytes.length + " 字节，请检查环境变量 ESQ_JWT_SECRET");
        }
        this.secretKey = Keys.hmacShaKeyFor(secretBytes);
        this.expireMillis = expireMinutes * 60 * 1000;
    }

    /**
     * 生成 JWT
     *
     * @param userId 用户 ID
     * @param phone  手机号
     * @return token 字符串
     */
    public String generateToken(Long userId, String phone) {
        Date now = new Date();
        Date expire = new Date(now.getTime() + expireMillis);
        return Jwts.builder()
                .subject(String.valueOf(userId))
                .claim("phone", phone)
                .issuedAt(now)
                .expiration(expire)
                .signWith(secretKey)
                .compact();
    }

    /**
     * 解析 JWT，非法或过期 token 抛出 JwtException
     *
     * @param token token 字符串
     * @return 登录用户信息
     */
    public LoginUser parseToken(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(secretKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();
        Long userId = Long.valueOf(claims.getSubject());
        String phone = String.valueOf(claims.get("phone"));
        return new LoginUser(userId, phone);
    }

    /**
     * 校验 token 是否有效
     *
     * @param token token 字符串
     * @return 是否有效
     */
    public boolean isValid(String token) {
        try {
            parseToken(token);
            return true;
        } catch (JwtException | IllegalArgumentException e) {
            logger.debug("JWT 校验失败: {}", e.getMessage());
            return false;
        }
    }
}
