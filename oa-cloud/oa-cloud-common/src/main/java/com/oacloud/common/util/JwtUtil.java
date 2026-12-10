package com.oacloud.common.util;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;

/**
 * JWT工具类
 *
 * <p>负责登录令牌（JSON Web Token）的生成与解析：登录成功后签发含用户身份的 Token，
 * 网关拿到 Token 后解析出 userId/username 透传给下游微服务。</p>
 *
 * <p>JWT 结构 = Header(算法) . Payload(claims 载荷) . Signature(签名)，
 * 签名保证了 Payload 不可被客户端篡改。</p>
 */
public class JwtUtil {

    /** JWT密钥：优先读 JWT_SECRET 环境变量，未设置时使用本地开发默认值（生产环境务必通过环境变量覆盖） */
    // HS256 算法要求密钥长度至少 256 位（32 字节），否则签名时会抛异常
    private static final String SECRET = resolveSecret();
    // 由字符串密钥构造 HMAC-SHA256 的 SecretKey 对象（类加载时构造一次，全局复用）
    private static final SecretKey SECRET_KEY = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));

    private static String resolveSecret() {
        String env = System.getenv("JWT_SECRET");
        if (env != null && !env.isBlank() && env.getBytes(StandardCharsets.UTF_8).length >= 32) {
            return env;
        }
        return "oa-cloud-secret-key-must-be-at-least-256-bits-long-for-hs256-algorithm";
    }

    /** Token过期时间: 24小时 */
    private static final long EXPIRE_TIME = 24 * 60 * 60 * 1000L;

    /**
     * 生成Token
     *
     * @param userId   用户ID（写入 claims 载荷）
     * @param username 用户名
     * @return 签名后的 JWT 字符串
     */
    public static String generateToken(Long userId, String username) {
        Map<String, Object> claims = new HashMap<>();
        claims.put("userId", userId);
        claims.put("username", username);
        return generateToken(claims);
    }

    /**
     * 生成Token (带角色信息)
     *
     * @param roleId 用户主角色ID，部分下游逻辑可直接从 Token 取角色免查库
     */
    public static String generateToken(Long userId, String username, Long roleId) {
        Map<String, Object> claims = new HashMap<>();
        claims.put("userId", userId);
        claims.put("username", username);
        claims.put("roleId", roleId);
        return generateToken(claims);
    }

    /**
     * 统一的 Token 构建入口：写入 claims 载荷 + 签发时间 + 过期时间，再用 HS256 签名。
     */
    private static String generateToken(Map<String, Object> claims) {
        Date now = new Date();
        // 过期时间 = 当前时间 + 24h
        Date expireDate = new Date(now.getTime() + EXPIRE_TIME);
        return Jwts.builder()
                .setClaims(claims)          // 自定义载荷（userId/username/roleId）
                .setIssuedAt(now)           // 签发时间（iat 标准字段）
                .setExpiration(expireDate)  // 过期时间（exp 标准字段，过期后解析直接抛异常）
                .signWith(SECRET_KEY, SignatureAlgorithm.HS256) // HS256 对称签名
                .compact();                 // 生成最终的 token 字符串
    }

    /**
     * 解析Token
     *
     * @return claims 载荷对象（含自定义字段与 iat/exp 标准字段）
     * @throws io.jsonwebtoken.JwtException 签名不匹配或 Token 格式非法时抛出
     */
    public static Claims parseToken(String token) {
        return Jwts.parserBuilder()
                .setSigningKey(SECRET_KEY)  // 用同一密钥验签，签名不符即抛异常
                .build()
                .parseClaimsJws(token)
                .getBody();
    }

    /**
     * 从Token获取用户ID
     */
    public static Long getUserId(String token) {
        Claims claims = parseToken(token);
        Object userId = claims.get("userId");
        return userId != null ? Long.valueOf(userId.toString()) : null;
    }

    /**
     * 从Token获取用户名
     */
    public static String getUsername(String token) {
        Claims claims = parseToken(token);
        return claims.get("username", String.class);
    }

    /**
     * 验证Token是否过期
     *
     * @return true=已过期或解析失败（解析失败按过期处理，宁可误杀不可放行）
     */
    public static boolean isExpired(String token) {
        try {
            Claims claims = parseToken(token);
            return claims.getExpiration().before(new Date());
        } catch (Exception e) {
            return true;
        }
    }

    /**
     * 验证Token有效性（签名合法且未过期即有效；任何解析异常都判为无效）
     */
    public static boolean validateToken(String token) {
        try {
            parseToken(token);
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
