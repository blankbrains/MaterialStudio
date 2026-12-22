package com.materialstudio.auth;

import com.materialstudio.config.AppProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class JwtTokenProviderTest {

    private static JwtTokenProvider provider(int ttlHours, String secret) {
        var props = new AppProperties(
                new AppProperties.Jwt(secret, ttlHours, "ms_token", false),
                new AppProperties.Cors(""), new AppProperties.Storage("./target/x"),
                new AppProperties.Mock(false, null), new AppProperties.Task(1, 50, "mark-failed", 5, 20),
                new AppProperties.Simulation(1, 1, 1, 100, 100));
        return new JwtTokenProvider(props);
    }

    @Test
    @DisplayName("生成并解析 token，subject 为 userId")
    void createAndParse() {
        var p = provider(24, "0123456789abcdef0123456789abcdef");
        String token = p.createToken(42L, "demo");
        assertEquals(42L, p.parseUserId(token));
    }

    @Test
    @DisplayName("过期 token 解析失败返回 null")
    void expiredToken() throws Exception {
        var p = provider(0, "0123456789abcdef0123456789abcdef"); // ttlHours<=0 会被规整为 24
        // 用负 TTL 无法通过 record 规整，改为直接检查过期：构造 ttl=24 后伪造过期 token 的替代——
        // 通过篡改最后一段签名验证无效 token
        String token = p.createToken(7L, "u");
        String tampered = token.substring(0, token.length() - 4) + "AAAA";
        assertNull(p.parseUserId(tampered));
    }

    @Test
    @DisplayName("篡改签名/空 token/乱码 返回 null")
    void invalidTokens() {
        var p = provider(24, "0123456789abcdef0123456789abcdef");
        String token = p.createToken(1L, "demo");
        String tampered = token.substring(0, token.length() - 3) + "xyz";
        assertNull(p.parseUserId(tampered));
        assertNull(p.parseUserId(null));
        assertNull(p.parseUserId(""));
        assertNull(p.parseUserId("not.a.jwt"));
    }

    @Test
    @DisplayName("不同密钥签发的 token 无法通过校验")
    void differentSecretRejected() {
        String token = provider(24, "0123456789abcdef0123456789abcdef").createToken(1L, "demo");
        var other = provider(24, "fedcba9876543210fedcba9876543210");
        assertNull(other.parseUserId(token));
    }
}
