package com.moyz.adi;

import com.moyz.adi.cs.config.CsModuleConfiguration;
import com.moyz.adi.ecommerce.config.EcommerceModuleConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BootstrapModuleAssemblyTest {

    @Test
    void bootstrapScanRootCoversEcommerceAndCsModules() {
        assertNotNull(BootstrapApplication.class.getAnnotation(SpringBootApplication.class));
        String scanRoot = BootstrapApplication.class.getPackageName();
        assertTrue(EcommerceModuleConfiguration.class.getPackageName().startsWith(scanRoot + "."));
        assertTrue(CsModuleConfiguration.class.getPackageName().startsWith(scanRoot + "."));
    }
}
