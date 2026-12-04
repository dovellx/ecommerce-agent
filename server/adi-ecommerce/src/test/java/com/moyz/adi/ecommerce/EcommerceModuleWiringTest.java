package com.moyz.adi.ecommerce;

import com.moyz.adi.common.enums.UserRoleEnum;
import com.moyz.adi.common.memory.shortterm.RedisChatMemoryStore;
import com.moyz.adi.ecommerce.config.EcommerceModuleConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Configuration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EcommerceModuleWiringTest {

    @Test
    void moduleConfigurationLivesUnderBootstrapScanRootAndSeesCommon() {
        assertNotNull(EcommerceModuleConfiguration.class.getAnnotation(Configuration.class));
        assertTrue(EcommerceModuleConfiguration.class.getPackageName().startsWith("com.moyz.adi.ecommerce"));
        assertEquals("ADMIN", UserRoleEnum.ADMIN.getValue());
        assertEquals("cs:memory:test-session", RedisChatMemoryStore.buildKey("test-session"));
    }
}
