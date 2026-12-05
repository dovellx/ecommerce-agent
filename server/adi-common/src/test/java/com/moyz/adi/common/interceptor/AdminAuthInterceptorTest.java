package com.moyz.adi.common.interceptor;

import com.moyz.adi.admin.controller.AdminPackageController;
import com.moyz.adi.adminx.AdminxPackageController;
import com.moyz.adi.chat.ChatPackageController;
import com.moyz.adi.common.annotation.RequireRoles;
import com.moyz.adi.common.base.ThreadContext;
import com.moyz.adi.common.entity.User;
import com.moyz.adi.common.enums.UserRoleEnum;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * RBAC 角色授权闸契约：
 * - 标注 {@link RequireRoles} 时按角色白名单校验（方法级覆盖类级），不限所在包；
 * - 未标注但位于 admin* 包内默认 fail-closed 仅允许 ADMIN（兼容历史 is_admin=true）；
 * - 未登录返回 401，已登录但角色不足返回 403；
 * - admin* 包之外未标注的处理器与非 HandlerMethod 请求直通。
 */
class AdminAuthInterceptorTest {

    private final AdminAuthInterceptor interceptor = new AdminAuthInterceptor();

    @AfterEach
    void cleanup() {
        ThreadContext.unload();
    }

    @Test
    void adminHandlerAllowsLegacyIsAdminUser() throws Exception {
        ThreadContext.setCurrentUser(legacyUser(true));

        assertTrue(preHandleAllowed(adminHandler()));
    }

    @Test
    void adminHandlerAllowsExplicitAdminRole() throws Exception {
        ThreadContext.setCurrentUser(roleUser(UserRoleEnum.ADMIN));

        assertTrue(preHandleAllowed(adminHandler()));
    }

    @Test
    void adminHandlerRejectsNonAdminUserWith403() throws Exception {
        ThreadContext.setCurrentUser(legacyUser(false));
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean allowed = interceptor.preHandle(request(), response, adminHandler());

        assertFalse(allowed);
        assertEquals(HttpServletResponse.SC_FORBIDDEN, response.getStatus());
    }

    @Test
    void adminHandlerRejectsOperatorWithoutAnnotationWith403() throws Exception {
        ThreadContext.setCurrentUser(roleUser(UserRoleEnum.OPERATOR));
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean allowed = interceptor.preHandle(request(), response, adminHandler());

        assertFalse(allowed);
        assertEquals(HttpServletResponse.SC_FORBIDDEN, response.getStatus());
    }

    @Test
    void adminHandlerRejectsMissingUserWith401() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean allowed = interceptor.preHandle(request(), response, adminHandler());

        assertFalse(allowed);
        assertEquals(HttpServletResponse.SC_UNAUTHORIZED, response.getStatus());
    }

    @Test
    void classLevelRequireRolesAllowsMatchingRolesAndRejectsOthers() throws Exception {
        HandlerMethod opEndpoint = handler(OperatorAndAdminController.class, "operatorEndpoint");

        ThreadContext.setCurrentUser(roleUser(UserRoleEnum.ADMIN));
        assertTrue(preHandleAllowed(opEndpoint));

        ThreadContext.setCurrentUser(roleUser(UserRoleEnum.OPERATOR));
        assertTrue(preHandleAllowed(opEndpoint));

        ThreadContext.setCurrentUser(roleUser(UserRoleEnum.AGENT));
        MockHttpServletResponse agentResp = new MockHttpServletResponse();
        assertFalse(interceptor.preHandle(request(), agentResp, opEndpoint));
        assertEquals(HttpServletResponse.SC_FORBIDDEN, agentResp.getStatus());

        ThreadContext.setCurrentUser(roleUser(UserRoleEnum.USER));
        MockHttpServletResponse userResp = new MockHttpServletResponse();
        assertFalse(interceptor.preHandle(request(), userResp, opEndpoint));
        assertEquals(HttpServletResponse.SC_FORBIDDEN, userResp.getStatus());

        ThreadContext.unload();
        MockHttpServletResponse anonResp = new MockHttpServletResponse();
        assertFalse(interceptor.preHandle(request(), anonResp, opEndpoint));
        assertEquals(HttpServletResponse.SC_UNAUTHORIZED, anonResp.getStatus());
    }

    @Test
    void methodLevelRequireRolesOverridesClassLevel() throws Exception {
        HandlerMethod adminOnlyMethod = handler(OperatorAndAdminController.class, "adminOnlyEndpoint");

        ThreadContext.setCurrentUser(roleUser(UserRoleEnum.ADMIN));
        assertTrue(preHandleAllowed(adminOnlyMethod));

        ThreadContext.setCurrentUser(roleUser(UserRoleEnum.OPERATOR));
        MockHttpServletResponse opResp = new MockHttpServletResponse();
        assertFalse(interceptor.preHandle(request(), opResp, adminOnlyMethod));
        assertEquals(HttpServletResponse.SC_FORBIDDEN, opResp.getStatus());

        HandlerMethod agentMethod = handler(OperatorAndAdminController.class, "agentEndpoint");
        ThreadContext.setCurrentUser(roleUser(UserRoleEnum.AGENT));
        assertTrue(preHandleAllowed(agentMethod));
    }

    @Test
    void chatPackageHandlerPassesNonAdminUser() throws Exception {
        ThreadContext.setCurrentUser(legacyUser(false));

        assertTrue(preHandleAllowed(handler(ChatPackageController.class, "endpoint")));
    }

    @Test
    void chatPackageHandlerPassesWithoutUser() throws Exception {
        assertTrue(preHandleAllowed(handler(ChatPackageController.class, "endpoint")));
    }

    @Test
    void adminxPackageStaysBehindTheGate() throws Exception {
        ThreadContext.setCurrentUser(legacyUser(false));
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean allowed = interceptor.preHandle(request(), response, handler(AdminxPackageController.class, "endpoint"));

        assertFalse(allowed);
        assertEquals(HttpServletResponse.SC_FORBIDDEN, response.getStatus());
    }

    @Test
    void adminxPackageAllowsAdminUser() throws Exception {
        ThreadContext.setCurrentUser(legacyUser(true));

        assertTrue(preHandleAllowed(handler(AdminxPackageController.class, "endpoint")));
    }

    @Test
    void nonHandlerMethodPassesWithoutUser() {
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean allowed = interceptor.preHandle(request(), response, new Object());

        assertTrue(allowed);
        assertEquals(HttpServletResponse.SC_OK, response.getStatus());
    }

    @Test
    void userRoleResolutionAndEnumParsing() {
        assertEquals(UserRoleEnum.ADMIN, UserRoleEnum.fromValue("admin"));
        assertEquals(UserRoleEnum.OPERATOR, UserRoleEnum.fromValue(" OPERATOR "));
        assertEquals(UserRoleEnum.AGENT, UserRoleEnum.fromValue("AGENT"));
        assertEquals(UserRoleEnum.USER, UserRoleEnum.fromValue("USER"));
        assertNull(UserRoleEnum.fromValue("UNKNOWN"));
        assertNull(UserRoleEnum.fromValue(""));
        assertNull(UserRoleEnum.fromValue(null));

        User legacyAdmin = legacyUser(true);
        assertEquals(UserRoleEnum.ADMIN, legacyAdmin.resolveRole());
        assertTrue(legacyAdmin.isSuperAdmin());

        User operator = roleUser(UserRoleEnum.OPERATOR);
        assertEquals(UserRoleEnum.OPERATOR, operator.resolveRole());
        assertFalse(operator.isSuperAdmin());
        assertTrue(operator.canManageOperations());
        assertTrue(legacyAdmin.canManageOperations());
        assertFalse(roleUser(UserRoleEnum.AGENT).canManageOperations());
        assertFalse(roleUser(UserRoleEnum.USER).canManageOperations());
    }

    @Test
    void asyncDispatchPassesWithoutThreadContextUserForSseCompletion() throws Exception {
        MockHttpServletRequest asyncReq = request();
        asyncReq.setDispatcherType(DispatcherType.ASYNC);
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertTrue(interceptor.preHandle(asyncReq, response, adminHandler()));
        assertEquals(HttpServletResponse.SC_OK, response.getStatus());
    }

    private boolean preHandleAllowed(HandlerMethod handler) {
        MockHttpServletResponse response = new MockHttpServletResponse();
        boolean allowed = interceptor.preHandle(request(), response, handler);
        assertEquals(HttpServletResponse.SC_OK, response.getStatus());
        return allowed;
    }

    private static MockHttpServletRequest request() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRequestURI("/admin/user/list");
        return request;
    }

    private static HandlerMethod adminHandler() throws Exception {
        return handler(AdminPackageController.class, "endpoint");
    }

    private static HandlerMethod handler(Class<?> controllerType, String methodName) throws Exception {
        return new HandlerMethod(controllerType.getDeclaredConstructor().newInstance(),
                controllerType.getDeclaredMethod(methodName));
    }

    private static User legacyUser(boolean isAdmin) {
        User user = new User();
        user.setId(7L);
        user.setIsAdmin(isAdmin);
        return user;
    }

    private static User roleUser(UserRoleEnum role) {
        User user = new User();
        user.setId(9L);
        user.setRole(role.getValue());
        user.setIsAdmin(role == UserRoleEnum.ADMIN);
        return user;
    }

    @RequireRoles({UserRoleEnum.ADMIN, UserRoleEnum.OPERATOR})
    static class OperatorAndAdminController {
        public void operatorEndpoint() {
        }

        @RequireRoles(UserRoleEnum.ADMIN)
        public void adminOnlyEndpoint() {
        }

        @RequireRoles({UserRoleEnum.ADMIN, UserRoleEnum.AGENT})
        public void agentEndpoint() {
        }
    }
}
