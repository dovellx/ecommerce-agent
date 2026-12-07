package com.moyz.adi.admin.controller.cs;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.moyz.adi.common.annotation.RequireRoles;
import com.moyz.adi.common.base.ThreadContext;
import com.moyz.adi.common.entity.AdiFile;
import com.moyz.adi.common.entity.User;
import com.moyz.adi.common.enums.UserRoleEnum;
import com.moyz.adi.common.service.FileService;
import com.moyz.adi.cs.dto.CsAgentProfileResp;
import com.moyz.adi.cs.dto.CsAgentSendMsgReq;
import com.moyz.adi.cs.dto.CsAgentSessionDetailResp;
import com.moyz.adi.cs.dto.CsAgentSessionItemResp;
import com.moyz.adi.cs.dto.CsAgentStatusReq;
import com.moyz.adi.cs.dto.CsAgentTransferReq;
import com.moyz.adi.cs.dto.CsCopilotSuggestionResp;
import com.moyz.adi.cs.dto.CsMessageResp;
import com.moyz.adi.cs.dto.CsQueueStatusResp;
import com.moyz.adi.cs.dto.CsSessionResp;
import com.moyz.adi.cs.dto.CsTicketDraftReq;
import com.moyz.adi.cs.entity.CsAgentProfile;
import com.moyz.adi.cs.entity.CsSession;
import com.moyz.adi.cs.enums.CsAgentWorkStatusEnum;
import com.moyz.adi.cs.service.CsAgentProfileService;
import com.moyz.adi.cs.service.CsAgentWorkbenchService;
import com.moyz.adi.cs.service.CsBotService;
import com.moyz.adi.cs.service.CsCopilotService;
import com.moyz.adi.cs.service.CsHandoffQueueService;
import com.moyz.adi.cs.service.CsSessionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.constraints.Min;
import org.springframework.http.MediaType;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 人工坐席工作台接口（RBAC：{@code ADMIN} / {@code AGENT} 可访问）。
 */
@Tag(name = "B端人工坐席工作台 | Admin CS Agent Workbench")
@RequireRoles({UserRoleEnum.ADMIN, UserRoleEnum.AGENT})
@Validated
@RestController
@RequestMapping("/admin/cs/agent")
public class AdminCsAgentWorkbenchController {

    @Resource
    private CsAgentProfileService csAgentProfileService;

    @Resource
    private CsHandoffQueueService csHandoffQueueService;

    @Resource
    private CsAgentWorkbenchService csAgentWorkbenchService;

    @Resource
    private CsCopilotService csCopilotService;

    @Resource
    private CsSessionService csSessionService;

    @Resource
    private CsBotService csBotService;

    @Resource
    private FileService fileService;

    @Operation(summary = "获取当前坐席档案与实时负载 | Get current agent profile")
    @GetMapping("/profile")
    public CsAgentProfileResp getMyProfile() {
        User user = ThreadContext.getCurrentUser();
        CsAgentProfile profile = csAgentProfileService.getOrCreateProfile(user);
        return csAgentProfileService.toResp(profile);
    }

    @Operation(summary = "更新坐席状态（在线/忙碌/小休/离线）并触发自动派单 | Update agent work status")
    @PostMapping("/status")
    public CsAgentProfileResp updateMyStatus(@RequestBody CsAgentStatusReq req) {
        User user = ThreadContext.getCurrentUser();
        CsAgentProfile updated = csAgentProfileService.updateStatus(user, req);
        if (CsAgentWorkStatusEnum.ONLINE.getValue().equals(updated.getWorkStatus())) {
            csHandoffQueueService.tryAutoDispatchForAgent(updated);
            updated = csAgentProfileService.getOrCreateProfile(user);
        }
        return csAgentProfileService.toResp(updated);
    }

    @Operation(summary = "坐席心跳保活 | Agent heartbeat")
    @PostMapping("/heartbeat")
    public CsAgentProfileResp heartbeat() {
        User user = ThreadContext.getCurrentUser();
        CsAgentProfile profile = csAgentProfileService.heartbeat(user.getId());
        if (profile == null) {
            profile = csAgentProfileService.getOrCreateProfile(user);
        }
        return csAgentProfileService.toResp(profile);
    }

    @Operation(summary = "查询可转接的其他在线坐席 | List transferable online agents")
    @GetMapping("/online-agents")
    public List<CsAgentProfileResp> listOnlineAgents() {
        User user = ThreadContext.getCurrentUser();
        return csAgentProfileService.listTransferableAgents(user.getId());
    }

    @Operation(summary = "查询接待中会话列表 | List active serving sessions")
    @GetMapping("/sessions/active")
    public List<CsAgentSessionItemResp> listActiveSessions(
            @RequestParam(defaultValue = "false") boolean all) {
        User user = ThreadContext.getCurrentUser();
        return csHandoffQueueService.listActiveSessionsForAgent(user, all);
    }

    @Operation(summary = "查询排队池会话列表 | List queued sessions pool")
    @GetMapping("/sessions/queue")
    public List<CsAgentSessionItemResp> listQueuedSessions(
            @RequestParam(required = false) String skillGroup) {
        return csHandoffQueueService.listQueuedSessions(skillGroup);
    }

    @Operation(summary = "查询会话工作台右栏聚合详情（画像/订单/售后/转接日志/摘要） | Get workbench session detail")
    @GetMapping("/sessions/{sessionUuid}/detail")
    public CsAgentSessionDetailResp getSessionDetail(@PathVariable String sessionUuid) {
        User user = ThreadContext.getCurrentUser();
        return csAgentWorkbenchService.getSessionDetail(user, sessionUuid);
    }

    @Operation(summary = "查询会话消息流 | List session messages for agent")
    @GetMapping("/sessions/{sessionUuid}/messages")
    public Page<CsMessageResp> listSessionMessages(
            @PathVariable String sessionUuid,
            @RequestParam(defaultValue = "1") @Min(1) Integer currentPage,
            @RequestParam(defaultValue = "100") @Min(1) Integer pageSize) {
        User user = ThreadContext.getCurrentUser();
        return csAgentWorkbenchService.listSessionMessages(user, sessionUuid, currentPage, pageSize);
    }

    @Operation(summary = "人工坐席发送消息（同步写入 RedisChatMemoryStore） | Send agent message")
    @PostMapping("/sessions/{sessionUuid}/messages")
    public CsMessageResp sendAgentMessage(@PathVariable String sessionUuid,
                                          @RequestBody CsAgentSendMsgReq req) {
        User user = ThreadContext.getCurrentUser();
        return csAgentWorkbenchService.sendAgentMessage(user, sessionUuid, req);
    }

    @Operation(summary = "手动抢单接管排队会话 | Claim queued session")
    @PostMapping("/sessions/{sessionUuid}/claim")
    public CsQueueStatusResp claimQueuedSession(@PathVariable String sessionUuid) {
        User user = ThreadContext.getCurrentUser();
        return csHandoffQueueService.claimQueuedSession(user, sessionUuid);
    }

    @Operation(summary = "坐席间转接会话（转指定坐席或目标技能组） | Transfer session")
    @PostMapping("/sessions/{sessionUuid}/transfer")
    public CsQueueStatusResp transferSession(@PathVariable String sessionUuid,
                                             @RequestBody(required = false) CsAgentTransferReq req) {
        User user = ThreadContext.getCurrentUser();
        return csHandoffQueueService.transferSession(user, sessionUuid, req);
    }

    @Operation(summary = "释放会话回 AI 托管 | Release session back to AI")
    @PostMapping("/sessions/{sessionUuid}/release-ai")
    public CsSessionResp releaseToAi(@PathVariable String sessionUuid,
                                     @RequestBody(required = false) Map<String, String> body) {
        User user = ThreadContext.getCurrentUser();
        String reason = body != null ? body.get("reason") : null;
        CsSession updated = csHandoffQueueService.releaseToAi(user, sessionUuid, reason);
        var bot = csBotService.findByUuid(updated.getBotUuid());
        return csSessionService.toResp(updated, bot != null ? bot.getName() : "");
    }

    @Operation(summary = "坐席结束会话并触发买家 CSAT 评价卡 | Close session as agent")
    @PostMapping("/sessions/{sessionUuid}/close")
    public CsSessionResp closeSession(@PathVariable String sessionUuid) {
        User user = ThreadContext.getCurrentUser();
        CsSession session = csAgentWorkbenchService.requireReadableSession(user, sessionUuid);
        CsSession closed = csHandoffQueueService.closeSession(session, "AGENT", user.getId());
        var bot = csBotService.findByUuid(closed.getBotUuid());
        return csSessionService.toResp(closed, bot != null ? bot.getName() : "");
    }

    @Operation(summary = "生成或刷新 AI 会话摘要 | Generate Copilot session summary")
    @PostMapping("/sessions/{sessionUuid}/copilot/summary")
    public CsCopilotSuggestionResp generateSummary(@PathVariable String sessionUuid) {
        User user = ThreadContext.getCurrentUser();
        CsSession session = csAgentWorkbenchService.requireReadableSession(user, sessionUuid);
        return csCopilotService.generateSummaryAndInitialSuggestions(session);
    }

    @Operation(summary = "获取 AI 候选回复与引用知识 | Generate Copilot reply suggestions")
    @PostMapping("/sessions/{sessionUuid}/copilot/suggest")
    public CsCopilotSuggestionResp generateSuggestions(@PathVariable String sessionUuid,
                                                       @RequestBody(required = false) Map<String, String> body) {
        User user = ThreadContext.getCurrentUser();
        CsSession session = csAgentWorkbenchService.requireReadableSession(user, sessionUuid);
        String latestQuery = body != null ? body.get("latestMessage") : null;
        return csCopilotService.generateRealtimeSuggestions(session, latestQuery, null);
    }

    @Operation(summary = "一键创建跟进工单草稿回执 | Create ticket draft from session")
    @PostMapping("/sessions/{sessionUuid}/ticket-draft")
    public CsMessageResp createTicketDraft(@PathVariable String sessionUuid,
                                           @RequestBody(required = false) CsTicketDraftReq req) {
        User user = ThreadContext.getCurrentUser();
        return csAgentWorkbenchService.createTicketDraft(user, sessionUuid, req);
    }

    @Operation(summary = "坐席上传聊天图片（生成买家与坐席通用访问地址） | Upload chat image as agent")
    @PostMapping(path = "/upload-image", headers = "content-type=multipart/form-data", produces = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, String> uploadChatImage(@RequestPart("file") MultipartFile file) {
        AdiFile saved = fileService.saveFile(file, true);
        fileService.attachRef(saved.getUuid());
        Map<String, String> resp = new LinkedHashMap<>();
        resp.put("uuid", saved.getUuid());
        resp.put("url", "/cs/api/files/public/" + saved.getUuid() + "." + saved.getExt());
        return resp;
    }
}
