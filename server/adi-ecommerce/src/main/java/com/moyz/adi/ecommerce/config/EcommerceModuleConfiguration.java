package com.moyz.adi.ecommerce.config;

import org.springframework.context.annotation.Configuration;

/**
 * 电商模拟业务域（{@code adi-ecommerce}）模块装配入口。
 * <p>
 * 位于 {@code com.moyz.adi.ecommerce} 下，由启动类 {@code com.moyz.adi.BootstrapApplication}
 * 自动扫描并装配；承载 {@code ec_*} 领域模型与统一 {@code EcommerceQueryPort}/{@code EcommerceActionPort} 适配层。
 * </p>
 */
@Configuration
public class EcommerceModuleConfiguration {
}
