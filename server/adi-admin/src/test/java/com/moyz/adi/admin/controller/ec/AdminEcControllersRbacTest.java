package com.moyz.adi.admin.controller.ec;

import com.moyz.adi.admin.controller.cs.AdminCsEngineController;
import com.moyz.adi.common.base.ThreadContext;
import com.moyz.adi.common.entity.User;
import com.moyz.adi.common.enums.UserRoleEnum;
import com.moyz.adi.common.interceptor.AdminAuthInterceptor;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;

import java.lang.reflect.Method;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AdminEcControllersRbacTest {

    private final AdminAuthInterceptor interceptor = new AdminAuthInterceptor();

    @AfterEach
    void cleanup() {
        ThreadContext.unload();
    }

    @Test
    void simulatedEcommerceControllersAllowAdminAndOperatorOnly() throws Exception {
        List<HandlerMethod> handlers = List.of(
                handler(AdminEcProductController.class, "detail", String.class),
                handler(AdminEcOrderController.class, "detail", String.class),
                handler(AdminEcAfterSaleController.class, "detail", String.class),
                handler(AdminCsEngineController.class, "listSystemTools"),
                handler(AdminCsEngineController.class, "reindexKnowledgeBase", String.class)
        );

        for (HandlerMethod hm : handlers) {
            ThreadContext.unload();
            MockHttpServletResponse anonResp = new MockHttpServletResponse();
            assertFalse(interceptor.preHandle(request(), anonResp, hm));
            assertEquals(HttpServletResponse.SC_UNAUTHORIZED, anonResp.getStatus());

            ThreadContext.setCurrentUser(userWithRole(UserRoleEnum.ADMIN));
            assertTrue(interceptor.preHandle(request(), new MockHttpServletResponse(), hm));

            ThreadContext.setCurrentUser(userWithRole(UserRoleEnum.OPERATOR));
            assertTrue(interceptor.preHandle(request(), new MockHttpServletResponse(), hm));

            ThreadContext.setCurrentUser(userWithRole(UserRoleEnum.AGENT));
            MockHttpServletResponse agentResp = new MockHttpServletResponse();
            assertFalse(interceptor.preHandle(request(), agentResp, hm));
            assertEquals(HttpServletResponse.SC_FORBIDDEN, agentResp.getStatus());

            ThreadContext.setCurrentUser(userWithRole(UserRoleEnum.USER));
            MockHttpServletResponse userResp = new MockHttpServletResponse();
            assertFalse(interceptor.preHandle(request(), userResp, hm));
            assertEquals(HttpServletResponse.SC_FORBIDDEN, userResp.getStatus());
        }
    }

    private static HandlerMethod handler(Class<?> clazz, String methodName, Class<?>... params) throws Exception {
        Method method = clazz.getDeclaredMethod(methodName, params);
        return new HandlerMethod(clazz.getDeclaredConstructor().newInstance(), method);
    }

    private static MockHttpServletRequest request() {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setRequestURI("/admin/ec/test");
        return req;
    }

    private static User userWithRole(UserRoleEnum role) {
        User u = new User();
        u.setId(1L);
        u.setRole(role.getValue());
        u.setIsAdmin(role == UserRoleEnum.ADMIN);
        return u;
    }
}
