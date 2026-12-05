package com.moyz.adi.admin.controller;

import com.moyz.adi.admin.controller.cs.AdminCsBotController;
import com.moyz.adi.admin.controller.cs.AdminCsEngineController;
import com.moyz.adi.common.base.ThreadContext;
import com.moyz.adi.common.dto.KbEditReq;
import com.moyz.adi.common.dto.workflow.WfAddReq;
import com.moyz.adi.common.dto.workflow.WorkflowRunReq;
import com.moyz.adi.common.entity.User;
import com.moyz.adi.common.enums.UserRoleEnum;
import com.moyz.adi.common.interceptor.AdminAuthInterceptor;
import com.moyz.adi.cs.dto.CsBotSaveReq;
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
 * Phase 3 管理端 RBAC 守卫测试：
 * - 知识库深度管理、文档/分段/QA、知识图谱、工作流画布与试运行、MCP/内置工具、客服机器人与口径指令、运营文件上传 -> 仅放行 ADMIN / OPERATOR；
 * - 文件清理（AdminFileController#del）保持仅放行 ADMIN。
 */
class AdminPhase3ControllersRbacTest {

    private final AdminAuthInterceptor interceptor = new AdminAuthInterceptor();

    @AfterEach
    void cleanup() {
        ThreadContext.unload();
    }

    @Test
    void phase3OpsControllersAllowAdminAndOperatorOnly() throws Exception {
        List<HandlerMethod> opsHandlers = List.of(
                handler(AdminKbController.class, "info", String.class),
                handler(AdminKbController.class, "saveOrUpdate", KbEditReq.class),
                handler(AdminKbController.class, "rebuild", String.class, String.class),
                handler(AdminDocumentController.class, "info", String.class),
                handler(AdminDocumentController.class, "autoGenerateQa", String.class),
                handler(AdminDocumentController.class, "uploadQa", String.class, MultipartFile.class),
                handler(AdminDocumentController.class, "qaImportTemplate"),
                handler(AdminDocumentSegmentController.class, "list", String.class, Integer.class, Integer.class),
                handler(AdminKbGraphController.class, "list", String.class, String.class, String.class, String.class, int.class),
                handler(AdminWorkflowController.class, "info", String.class),
                handler(AdminWorkflowController.class, "add", WfAddReq.class),
                handler(AdminWorkflowController.class, "sseRun", String.class, WorkflowRunReq.class),
                handler(AdminWorkflowController.class, "availableComponents"),
                handler(AdminWorkflowRuntimeController.class, "page", String.class, Integer.class, Integer.class),
                handler(AdminMcpController.class, "del", String.class),
                handler(AdminCsBotController.class, "list"),
                handler(AdminCsBotController.class, "save", CsBotSaveReq.class),
                handler(AdminCsBotController.class, "setDefault", String.class),
                handler(AdminCsEngineController.class, "listSelectableModels", String.class, Boolean.class),
                handler(AdminCsEngineController.class, "updateBotInstruction", String.class, String.class, AdminCsEngineController.BotInstructionCreateReq.class),
                handler(AdminCsEngineController.class, "deleteBotInstruction", String.class, String.class),
                handler(AdminFileController.class, "upload", MultipartFile.class),
                handler(AdminFileController.class, "imageUpload", MultipartFile.class)
        );

        for (HandlerMethod hm : opsHandlers) {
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

    @Test
    void fileCleanupDeleteRemainsAdminOnly() throws Exception {
        HandlerMethod delCleanup = handler(AdminFileController.class, "del", String.class);

        ThreadContext.setCurrentUser(userWithRole(UserRoleEnum.ADMIN));
        assertTrue(interceptor.preHandle(request(), new MockHttpServletResponse(), delCleanup));

        ThreadContext.setCurrentUser(userWithRole(UserRoleEnum.OPERATOR));
        MockHttpServletResponse opResp = new MockHttpServletResponse();
        assertFalse(interceptor.preHandle(request(), opResp, delCleanup));
        assertEquals(HttpServletResponse.SC_FORBIDDEN, opResp.getStatus());
    }

    private static HandlerMethod handler(Class<?> clazz, String methodName, Class<?>... params) throws Exception {
        Method method = clazz.getDeclaredMethod(methodName, params);
        return new HandlerMethod(clazz.getDeclaredConstructor().newInstance(), method);
    }

    private static MockHttpServletRequest request() {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setRequestURI("/admin/phase3/test");
        return req;
    }

    private static User userWithRole(UserRoleEnum role) {
        User u = new User();
        u.setId(10L);
        u.setRole(role.getValue());
        u.setIsAdmin(role == UserRoleEnum.ADMIN);
        return u;
    }
}
