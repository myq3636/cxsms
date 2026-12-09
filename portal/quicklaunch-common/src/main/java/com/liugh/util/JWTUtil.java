package com.liugh.util;

import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTVerifier;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.JWTDecodeException;
import com.auth0.jwt.interfaces.DecodedJWT;

import java.io.UnsupportedEncodingException;
import java.util.Date;

/**
 * @author liugh
 * @since 2018-05-07
 */
public class JWTUtil {

    // 过期时间1天
    private static final long EXPIRE_TIME = 24*60*60*1000;

    /**
     * 签名密钥的服务端部分（jwt.secret，启动时由 JwtSecretConfig 设置；docs/Portal安全与性能改造说明.md S1）。
     * 原来只用用户名做密钥，知道用户名和 id 就能伪造 token；现在密钥是 serverSecret + ":" + 用户名，
     * 改了用户名旧 token 仍会失效。没有配置时每次启动随机生成（重启后要重新登录）。
     */
    private static volatile String serverSecret = randomSecret();

    public static void setServerSecret(String secret) {
        serverSecret = secret == null || secret.trim().length() < 32 ? randomSecret() : secret.trim();
    }

    public static boolean isServerSecretConfigured(String secret) {
        return secret != null && secret.trim().length() >= 32;
    }

    private static String randomSecret() {
        byte[] b = new byte[32];
        new java.security.SecureRandom().nextBytes(b);
        return java.util.Base64.getEncoder().encodeToString(b);
    }

    private static Algorithm algorithm(String username) throws UnsupportedEncodingException {
        return Algorithm.HMAC256(serverSecret + ":" + username);
    }

    /**
     * 校验token是否正确
     * @param token 密钥
     * @param secret 用户的密码
     * @return 是否正确
     */
    public static boolean verify(String token, String userNo, String secret) {
        try {
            Algorithm algorithm = algorithm(secret);
            JWTVerifier verifier = JWT.require(algorithm)
                    .withClaim("userNo", userNo)
                    .build();
            verifier.verify(token);
            return true;
        } catch (Exception exception) {
            return false;
        }
    }

    /**
     * 获得token中的信息无需secret解密也能获得
     * @return token中包含的用户名
     */
    public static String getUserNo(String token) {
        try {
            DecodedJWT jwt = JWT.decode(token);
            return jwt.getClaim("userNo").asString();
        } catch (JWTDecodeException e) {
            return null;
        }
    }

    /**
     * 生成签名,指定时间后过期,一经生成不可修改，令牌在指定时间内一直有效
     * @param userNo 用户编号
     * @param secret 用户的密码
     * @return 加密的token
     */
    public static String sign(String userNo, String secret) {
        try {
            Date date = new Date(System.currentTimeMillis()+EXPIRE_TIME);
            Algorithm algorithm = algorithm(secret);
            // 附带username信息
            return JWT.create()
                    .withClaim("userNo", userNo)
                    .withExpiresAt(date)
                    .sign(algorithm);
        } catch (Exception e) {
            return null;
        }
    }
}
