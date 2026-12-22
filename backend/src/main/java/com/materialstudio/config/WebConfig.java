package com.materialstudio.config;

import org.springframework.context.annotation.Configuration;

/**
 * 静态资源说明：demo 素材位于 classpath:/static/demo/**，Spring Boot 默认映射为 /demo/**。
 * 所有 /api/** 由控制器处理；开发期 Next BFF 亦可反向代理 /demo/** 到后端。
 */
@Configuration
public class WebConfig {
}
