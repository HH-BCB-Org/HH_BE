package com.example.util;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;

import java.security.Key;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;

/**
 * JWT工具类
 * 用于生成和验证Token
 * 
 * @author 伙伙开发团队
 */
public class JwtUtil {
    
    /**
     * JWT密钥（生产环境请通过环境变量配置）
     */
    private static final String SECRET_KEY = "huohuo-app-secret-key-2024-change-in-production";
    
    /**
     * Token过期时间：7天（毫秒）
     */
    private static final long EXPIRATION_TIME = 7 * 24 * 60 * 60 * 1000L;
    
    /**
     * 签发者
     */
    private static final String ISSUER = "huohuo";
    
    /**
     * 生成签名密钥
     */
    private static Key getSigningKey() {
        return Keys.hmacShaKeyFor(SECRET_KEY.getBytes());
    }
    
    /**
     * 生成Token
     * 
     * @param userId 用户ID
     * @param username 用户名
     * @param platform 登录平台：miniprogram/web/app
     * @return JWT Token
     */
    public static String generateToken(Long userId, String username, String platform) {
        Map<String, Object> claims = new HashMap<>();
        claims.put("userId", userId);
        claims.put("username", username);
        claims.put("platform", platform);
        
        Date now = new Date();
        Date expiration = new Date(now.getTime() + EXPIRATION_TIME);
        
        return Jwts.builder()
                .setClaims(claims)
                .setIssuer(ISSUER)
                .setIssuedAt(now)
                .setExpiration(expiration)
                .signWith(getSigningKey(), SignatureAlgorithm.HS256)
                .compact();
    }
    
    /**
     * 验证Token并获取Claims
     * 
     * @param token JWT Token
     * @return Claims，如果验证失败返回null
     */
    public static Claims validateToken(String token) {
        try {
            return Jwts.parserBuilder()
                    .setSigningKey(getSigningKey())
                    .build()
                    .parseClaimsJws(token)
                    .getBody();
        } catch (Exception e) {
            // Token无效、过期等
            return null;
        }
    }
    
    /**
     * 从Token中获取用户ID
     * 
     * @param token JWT Token
     * @return 用户ID，验证失败返回null
     */
    public static Long getUserIdFromToken(String token) {
        Claims claims = validateToken(token);
        if (claims != null) {
            Object userIdObj = claims.get("userId");
            if (userIdObj instanceof Integer) {
                return ((Integer) userIdObj).longValue();
            }
            return (Long) userIdObj;
        }
        return null;
    }
    
    /**
     * 从Token中获取用户名
     * 
     * @param token JWT Token
     * @return 用户名，验证失败返回null
     */
    public static String getUsernameFromToken(String token) {
        Claims claims = validateToken(token);
        return claims != null ? (String) claims.get("username") : null;
    }
    
    /**
     * 从Token中获取登录平台
     * 
     * @param token JWT Token
     * @return 平台，验证失败返回null
     */
    public static String getPlatformFromToken(String token) {
        Claims claims = validateToken(token);
        return claims != null ? (String) claims.get("platform") : null;
    }
    
    /**
     * 检查Token是否过期
     * 
     * @param token JWT Token
     * @return true-过期
     */
    public static boolean isTokenExpired(String token) {
        Claims claims = validateToken(token);
        if (claims != null) {
            Date expiration = claims.getExpiration();
            return expiration.before(new Date());
        }
        return true;
    }
    
    /**
     * 刷新Token
     * 
     * @param token 旧Token
     * @return 新Token，刷新失败返回null
     */
    public static String refreshToken(String token) {
        Claims claims = validateToken(token);
        if (claims != null && !isTokenExpired(token)) {
            Long userId = getUserIdFromToken(token);
            String username = getUsernameFromToken(token);
            String platform = getPlatformFromToken(token);
            return generateToken(userId, username, platform);
        }
        return null;
    }
    
    /**
     * 从Authorization头中提取Token
     * 
     * @param authHeader Authorization头
     * @return Token，格式不正确返回null
     */
    public static String extractTokenFromHeader(String authHeader) {
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            return authHeader.substring(7);
        }
        return null;
    }
}
