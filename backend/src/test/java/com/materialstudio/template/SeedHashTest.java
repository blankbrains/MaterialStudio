package com.materialstudio.template;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 校验 V2__seed.sql 中写入的演示账号 BCrypt 哈希与文档密码一致（防止改动种子时密码失配） */
class SeedHashTest {

    private static final String DEMO_HASH = "$2a$10$LEMXgjoalL1LMoei.FpqAu/n4HhdoneFE0DZzRf00N4VhepnONGfe";
    private static final String ALICE_HASH = "$2a$10$hnFeGAyaGpSiZT81FF4uKul4Bhf/DBJJmMcnCwt.TAmwy2XFw910y";

    @Test
    @DisplayName("种子 demo/alice 哈希与 README 约定的密码匹配")
    void seedHashesMatch() {
        var enc = new BCryptPasswordEncoder();
        assertTrue(enc.matches("demo123456", DEMO_HASH), "demo 密码哈希不匹配");
        assertTrue(enc.matches("alice123456", ALICE_HASH), "alice 密码哈希不匹配");
        assertFalse(enc.matches("wrong-password", DEMO_HASH));
    }
}
