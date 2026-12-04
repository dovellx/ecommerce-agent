package com.moyz.adi.cs;

import com.moyz.adi.common.annotation.RequireRoles;
import com.moyz.adi.common.enums.UserRoleEnum;
import com.moyz.adi.cs.config.CsModuleConfiguration;
import com.moyz.adi.ecommerce.config.EcommerceModuleConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Configuration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CsModuleWiringTest {

    @Test
    void moduleConfigurationSeesCommonAndEcommerce() {
        assertNotNull(CsModuleConfiguration.class.getAnnotation(Configuration.class));
        assertNotNull(EcommerceModuleConfiguration.class.getAnnotation(Configuration.class));
        assertTrue(CsModuleConfiguration.class.getPackageName().startsWith("com.moyz.adi.cs"));
        assertNotNull(RequireRoles.class);
        assertEquals("AGENT", UserRoleEnum.AGENT.getValue());
    }
}
