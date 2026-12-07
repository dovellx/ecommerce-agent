package com.moyz.adi.admin.controller;

import com.moyz.adi.admin.controller.cs.AdminCsAnalyticsController;
import com.moyz.adi.admin.controller.cs.AdminCsQualityController;
import com.moyz.adi.admin.controller.cs.AdminCsTicketController;
import com.moyz.adi.common.base.ThreadContext;
import com.moyz.adi.common.entity.User;
import com.moyz.adi.common.enums.UserRoleEnum;
import com.moyz.adi.common.interceptor.AdminAuthInterceptor;
import com.moyz.adi.cs.dto.CsPromoteFaqReq;
import com.moyz.adi.cs.dto.CsQualitySessionSearchReq;
import com.moyz.adi.cs.dto.CsTicketSearchReq;
import com.moyz.adi.cs.dto.CsTicketUpdateStatusReq;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;

import java.lang.reflect.Method;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 5 工单中心、运营大盘、质检复盘与知识飞轮控制器 RBAC 守卫测试：
 * - AdminCsTicketController：一般工单接口放行 ADMIN / OPERATOR / AGENT，拒绝 USER；手动触发 SLA 巡检仅放行 ADMIN / OPERATOR；
 * - AdminCsAnalyticsController：仅放行 ADMIN / OPERATOR，拒绝 AGENT / USER；
 * - AdminCsQualityController：质检与聚类仅放行 ADMIN / OPERATOR；一键沉淀 FAQ 额外放行 AGENT（坐席工作台反哺）。
 */
class AdminPhase5ControllersRbacTest {

    private final AdminAuthInterceptor interceptor = new AdminAuthInterceptor();

    @AfterEach
    void cleanup() {
        ThreadContext.unload();
    }

    @Test
    void ticketControllerEnforcesRoleMatrix() throws Exception {
        List<HandlerMethod> sharedHandlers = List.of(
                handler(AdminCsTicketController.class, "search", CsTicketSearchReq.class, Integer.class, Integer.class),
                handler(AdminCsTicketController.class, "stats"),
                handler(AdminCsTicketController.class, "detail", String.class),
                handler(AdminCsTicketController.class, "updateStatus", String.class, CsTicketUpdateStatusReq.class)
        );
        for (HandlerMethod hm : sharedHandlers) {
            assertAllowed(hm, UserRoleEnum.ADMIN);
            assertAllowed(hm, UserRoleEnum.OPERATOR);
            assertAllowed(hm, UserRoleEnum.AGENT);
            assertForbidden(hm, UserRoleEnum.USER);
            assertUnauthorized(hm);
        }

        HandlerMethod slaInspect = handler(AdminCsTicketController.class, "inspectSla");
        assertAllowed(slaInspect, UserRoleEnum.ADMIN);
        assertAllowed(slaInspect, UserRoleEnum.OPERATOR);
        assertForbidden(slaInspect, UserRoleEnum.AGENT);
        assertForbidden(slaInspect, UserRoleEnum.USER);
    }

    @Test
    void analyticsAndQualityControllersEnforceRoleMatrix() throws Exception {
        List<HandlerMethod> opsOnlyHandlers = List.of(
                handler(AdminCsAnalyticsController.class, "overview", Integer.class),
                handler(AdminCsQualityController.class, "searchSessions", CsQualitySessionSearchReq.class, Integer.class, Integer.class),
                handler(AdminCsQualityController.class, "sessionMessages", String.class),
                handler(AdminCsQualityController.class, "missedQuestions", Integer.class, Integer.class)
        );
        for (HandlerMethod hm : opsOnlyHandlers) {
            assertAllowed(hm, UserRoleEnum.ADMIN);
            assertAllowed(hm, UserRoleEnum.OPERATOR);
            assertForbidden(hm, UserRoleEnum.AGENT);
            assertForbidden(hm, UserRoleEnum.USER);
            assertUnauthorized(hm);
        }

        // One-click promote to FAQ is also allowed for AGENT (agent workbench knowledge flywheel)
        HandlerMethod promoteFaq = handler(AdminCsQualityController.class, "promoteFaq", CsPromoteFaqReq.class);
        assertAllowed(promoteFaq, UserRoleEnum.ADMIN);
        assertAllowed(promoteFaq, UserRoleEnum.OPERATOR);
        assertAllowed(promoteFaq, UserRoleEnum.AGENT);
        assertForbidden(promoteFaq, UserRoleEnum.USER);
    }

    private void assertAllowed(HandlerMethod hm, UserRoleEnum role) throws Exception {
        ThreadContext.setCurrentUser(userWithRole(role));
        assertTrue(interceptor.preHandle(request(), new MockHttpServletResponse(), hm),
                "Expected " + role + " allowed for " + hm.getMethod().getName());
    }

    private void assertForbidden(HandlerMethod hm, UserRoleEnum role) throws Exception {
        ThreadContext.setCurrentUser(userWithRole(role));
        MockHttpServletResponse resp = new MockHttpServletResponse();
        assertFalse(interceptor.preHandle(request(), resp, hm),
                "Expected " + role + " forbidden for " + hm.getMethod().getName());
        assertEquals(HttpServletResponse.SC_FORBIDDEN, resp.getStatus());
    }

    private void assertUnauthorized(HandlerMethod hm) throws Exception {
        ThreadContext.unload();
        MockHttpServletResponse resp = new MockHttpServletResponse();
        assertFalse(interceptor.preHandle(request(), resp, hm));
        assertEquals(HttpServletResponse.SC_UNAUTHORIZED, resp.getStatus());
    }

    private static HandlerMethod handler(Class<?> clazz, String methodName, Class<?>... params) throws Exception {
        Method method = clazz.getDeclaredMethod(methodName, params);
        return new HandlerMethod(clazz.getDeclaredConstructor().newInstance(), method);
    }

    private static MockHttpServletRequest request() {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setRequestURI("/admin/cs/phase5/test");
        return req;
    }

    private static User userWithRole(UserRoleEnum role) {
        User u = new User();
        u.setId(30L);
        u.setRole(role.getValue());
        u.setIsAdmin(role == UserRoleEnum.ADMIN);
        return u;
    }
}
