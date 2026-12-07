package com.moyz.adi.admin.controller;

import com.moyz.adi.admin.controller.cs.AdminCsAgentWorkbenchController;
import com.moyz.adi.admin.controller.cs.AdminCsQuickReplyController;
import com.moyz.adi.common.base.ThreadContext;
import com.moyz.adi.common.entity.User;
import com.moyz.adi.common.enums.UserRoleEnum;
import com.moyz.adi.common.interceptor.AdminAuthInterceptor;
import com.moyz.adi.cs.dto.CsAgentSendMsgReq;
import com.moyz.adi.cs.dto.CsAgentStatusReq;
import com.moyz.adi.cs.dto.CsQuickReplySaveReq;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.multipart.MultipartFile;

import java.lang.reflect.Method;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 4 坐席工作台与快捷短语 RBAC 守卫测试：
 * - AdminCsAgentWorkbenchController：仅放行 ADMIN / AGENT，拒绝 OPERATOR / USER；
 * - AdminCsQuickReplyController：放行 ADMIN / OPERATOR / AGENT，拒绝 USER。
 */
class AdminPhase4ControllersRbacTest {

    private final AdminAuthInterceptor interceptor = new AdminAuthInterceptor();

    @AfterEach
    void cleanup() {
        ThreadContext.unload();
    }

    @Test
    void agentWorkbenchAllowsAdminAndAgentOnly() throws Exception {
        List<HandlerMethod> workbenchHandlers = List.of(
                handler(AdminCsAgentWorkbenchController.class, "getMyProfile"),
                handler(AdminCsAgentWorkbenchController.class, "updateMyStatus", CsAgentStatusReq.class),
                handler(AdminCsAgentWorkbenchController.class, "listActiveSessions", boolean.class),
                handler(AdminCsAgentWorkbenchController.class, "listQueuedSessions", String.class),
                handler(AdminCsAgentWorkbenchController.class, "getSessionDetail", String.class),
                handler(AdminCsAgentWorkbenchController.class, "sendAgentMessage", String.class, CsAgentSendMsgReq.class),
                handler(AdminCsAgentWorkbenchController.class, "claimQueuedSession", String.class),
                handler(AdminCsAgentWorkbenchController.class, "releaseToAi", String.class, java.util.Map.class),
                handler(AdminCsAgentWorkbenchController.class, "closeSession", String.class),
                handler(AdminCsAgentWorkbenchController.class, "generateSummary", String.class),
                handler(AdminCsAgentWorkbenchController.class, "uploadChatImage", MultipartFile.class)
        );

        for (HandlerMethod hm : workbenchHandlers) {
            ThreadContext.unload();
            MockHttpServletResponse anon = new MockHttpServletResponse();
            assertFalse(interceptor.preHandle(request(), anon, hm));
            assertEquals(HttpServletResponse.SC_UNAUTHORIZED, anon.getStatus());

            ThreadContext.setCurrentUser(userWithRole(UserRoleEnum.ADMIN));
            assertTrue(interceptor.preHandle(request(), new MockHttpServletResponse(), hm));

            ThreadContext.setCurrentUser(userWithRole(UserRoleEnum.AGENT));
            assertTrue(interceptor.preHandle(request(), new MockHttpServletResponse(), hm));

            ThreadContext.setCurrentUser(userWithRole(UserRoleEnum.OPERATOR));
            MockHttpServletResponse opResp = new MockHttpServletResponse();
            assertFalse(interceptor.preHandle(request(), opResp, hm));
            assertEquals(HttpServletResponse.SC_FORBIDDEN, opResp.getStatus());

            ThreadContext.setCurrentUser(userWithRole(UserRoleEnum.USER));
            MockHttpServletResponse userResp = new MockHttpServletResponse();
            assertFalse(interceptor.preHandle(request(), userResp, hm));
            assertEquals(HttpServletResponse.SC_FORBIDDEN, userResp.getStatus());
        }
    }

    @Test
    void quickRepliesAllowAdminOperatorAndAgentOnly() throws Exception {
        List<HandlerMethod> handlers = List.of(
                handler(AdminCsQuickReplyController.class, "list", String.class, String.class, String.class),
                handler(AdminCsQuickReplyController.class, "save", CsQuickReplySaveReq.class),
                handler(AdminCsQuickReplyController.class, "delete", String.class)
        );

        for (HandlerMethod hm : handlers) {
            ThreadContext.setCurrentUser(userWithRole(UserRoleEnum.ADMIN));
            assertTrue(interceptor.preHandle(request(), new MockHttpServletResponse(), hm));

            ThreadContext.setCurrentUser(userWithRole(UserRoleEnum.OPERATOR));
            assertTrue(interceptor.preHandle(request(), new MockHttpServletResponse(), hm));

            ThreadContext.setCurrentUser(userWithRole(UserRoleEnum.AGENT));
            assertTrue(interceptor.preHandle(request(), new MockHttpServletResponse(), hm));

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
        req.setRequestURI("/admin/cs/agent/test");
        return req;
    }

    private static User userWithRole(UserRoleEnum role) {
        User u = new User();
        u.setId(20L);
        u.setRole(role.getValue());
        u.setIsAdmin(role == UserRoleEnum.ADMIN);
        return u;
    }
}
