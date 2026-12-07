package com.moyz.adi.cs.ws;

import com.moyz.adi.common.entity.User;
import com.moyz.adi.common.util.JsonUtil;
import com.moyz.adi.cs.dto.CsAgentSendMsgReq;
import com.moyz.adi.cs.dto.CsAgentStatusReq;
import com.moyz.adi.cs.entity.CsAgentProfile;
import com.moyz.adi.cs.entity.CsSession;
import com.moyz.adi.cs.enums.CsAgentWorkStatusEnum;
import com.moyz.adi.cs.service.CsAgentProfileService;
import com.moyz.adi.cs.service.CsAgentWorkbenchService;
import com.moyz.adi.cs.service.CsHandoffQueueService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.JsonNode;

import java.util.Map;

/**
 * B 端人工坐席工作台 WebSocket 处理器（{@code /ws/agent}）。
 * <p>
 * 支持上行事件：{@code PING}（刷新坐席心跳 TTL）、{@code SEND_MSG}、{@code AGENT_STATUS_CHANGE}、{@code TYPING}。
 * </p>
 */
@Slf4j
@Component
public class CsAgentWebSocketHandler extends TextWebSocketHandler {

    @Resource
    private CsWsSessionRegistry sessionRegistry;

    @Resource
    private CsWsRedisBroadcaster wsBroadcaster;

    @Resource
    private CsAgentProfileService csAgentProfileService;

    @Resource
    private CsAgentWorkbenchService csAgentWorkbenchService;

    @Resource
    private CsHandoffQueueService csHandoffQueueService;

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        User agentUser = extractAgentUser(session);
        if (agentUser == null || StringUtils.isBlank(agentUser.getUuid())) {
            closeQuietly(session, CloseStatus.NOT_ACCEPTABLE);
            return;
        }
        sessionRegistry.registerAgent(agentUser.getUuid(), session);
        CsAgentProfile profile = csAgentProfileService.getOrCreateProfile(agentUser);
        csAgentProfileService.heartbeat(agentUser.getId());

        sessionRegistry.sendDirect(session, CsWsFrame.of(CsWsEventType.CONNECTED, null, Map.of(
                "role", CsWsBroadcastEnvelope.TARGET_AGENT,
                "principalUuid", agentUser.getUuid(),
                "displayName", profile.getDisplayName(),
                "workStatus", profile.getWorkStatus(),
                "serverTime", System.currentTimeMillis()
        )));
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        Object uuid = session.getAttributes().get(CsWsHandshakeInterceptor.ATTR_AGENT_USER_UUID);
        if (uuid instanceof String s && StringUtils.isNotBlank(s)) {
            sessionRegistry.unregisterAgent(s, session);
        }
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        String raw = message.getPayload();
        if (StringUtils.isBlank(raw)) {
            return;
        }
        JsonNode root;
        try {
            root = JsonUtil.toJsonNode(raw);
        } catch (Exception e) {
            sendError(session, null, null, "A_PARAMS_ERROR", "非法 JSON 帧");
            return;
        }
        String event = root.path("event").asText("").trim().toUpperCase();
        String requestId = root.path("requestId").asText(null);
        String sessionUuid = root.path("sessionUuid").asText("");
        JsonNode data = root.path("data");

        User agentUser = extractAgentUser(session);
        if (agentUser == null) {
            sendError(session, requestId, sessionUuid, "A_USER_NOT_AUTH", "坐席会话未鉴权");
            return;
        }

        switch (event) {
            case CsWsEventType.PING -> {
                csAgentProfileService.heartbeat(agentUser.getId());
                sessionRegistry.sendDirect(session, CsWsFrame.of(CsWsEventType.PONG, requestId, null,
                        Map.of("serverTime", System.currentTimeMillis())));
            }
            case CsWsEventType.SEND_MSG -> handleAgentSendMsg(session, agentUser, requestId, sessionUuid, data);
            case CsWsEventType.AGENT_STATUS_CHANGE -> handleStatusChange(session, agentUser, requestId, data);
            case CsWsEventType.TYPING -> handleTyping(agentUser, sessionUuid, data);
            default -> sendError(session, requestId, sessionUuid, "A_PARAMS_ERROR", "不支持的上行事件类型: " + event);
        }
    }

    private void handleAgentSendMsg(WebSocketSession wsSession,
                                    User agentUser,
                                    String requestId,
                                    String frameSessionUuid,
                                    JsonNode data) {
        String sessionUuid = StringUtils.defaultIfBlank(frameSessionUuid, data.path("sessionUuid").asText(""));
        CsAgentSendMsgReq req = new CsAgentSendMsgReq();
        req.setMsgType(data.path("msgType").asText("TEXT"));
        req.setContent(data.path("content").asText(""));
        if (data.has("payload") && !data.get("payload").isNull()) {
            req.setPayload(data.get("payload"));
        }
        try {
            csAgentWorkbenchService.sendAgentMessage(agentUser, sessionUuid, req);
        } catch (Exception e) {
            sendError(wsSession, requestId, sessionUuid, "B_AGENT_SEND_FAILED", e.getMessage());
        }
    }

    private void handleStatusChange(WebSocketSession wsSession, User agentUser, String requestId, JsonNode data) {
        CsAgentStatusReq req = new CsAgentStatusReq();
        req.setWorkStatus(data.path("workStatus").asText(""));
        try {
            CsAgentProfile updated = csAgentProfileService.updateStatus(agentUser, req);
            if (CsAgentWorkStatusEnum.ONLINE.getValue().equals(updated.getWorkStatus())) {
                csHandoffQueueService.tryAutoDispatchForAgent(updated);
            }
        } catch (Exception e) {
            sendError(wsSession, requestId, null, "B_AGENT_STATUS_FAILED", e.getMessage());
        }
    }

    private void handleTyping(User agentUser, String frameSessionUuid, JsonNode data) {
        String sessionUuid = StringUtils.defaultIfBlank(frameSessionUuid, data.path("sessionUuid").asText(""));
        if (StringUtils.isBlank(sessionUuid)) {
            return;
        }
        boolean isTyping = data.path("isTyping").asBoolean(true);
        try {
            CsSession session = csAgentWorkbenchService.requireReadableSession(agentUser, sessionUuid);
            wsBroadcaster.sendToCustomer(session.getCustomerUuid(),
                    CsWsFrame.of(CsWsEventType.TYPING, sessionUuid, Map.of(
                            "sessionUuid", sessionUuid,
                            "senderType", "AGENT",
                            "senderUuid", agentUser.getUuid(),
                            "isTyping", isTyping
                    )));
        } catch (Exception e) {
            log.debug("Ignored agent typing frame: {}", e.getMessage());
        }
    }

    private User extractAgentUser(WebSocketSession session) {
        Object idObj = session.getAttributes().get(CsWsHandshakeInterceptor.ATTR_AGENT_USER_ID);
        Object uuidObj = session.getAttributes().get(CsWsHandshakeInterceptor.ATTR_AGENT_USER_UUID);
        if (!(idObj instanceof Long userId) || !(uuidObj instanceof String userUuid)) {
            return null;
        }
        User u = new User();
        u.setId(userId);
        u.setUuid(userUuid);
        Object nameObj = session.getAttributes().get(CsWsHandshakeInterceptor.ATTR_AGENT_NAME);
        if (nameObj instanceof String name) {
            u.setName(name);
        }
        Object roleObj = session.getAttributes().get(CsWsHandshakeInterceptor.ATTR_AGENT_ROLE);
        if (roleObj instanceof String role) {
            u.setRole(role);
            u.setIsAdmin("ADMIN".equalsIgnoreCase(role));
        }
        return u;
    }

    private void sendError(WebSocketSession session, String requestId, String sessionUuid, String code, String message) {
        sessionRegistry.sendDirect(session, CsWsFrame.of(CsWsEventType.ERROR, requestId, sessionUuid, Map.of(
                "code", StringUtils.defaultIfBlank(code, "ERROR"),
                "message", StringUtils.defaultIfBlank(message, "操作失败")
        )));
    }

    private void closeQuietly(WebSocketSession session, CloseStatus status) {
        try {
            session.close(status);
        } catch (Exception ignored) {
        }
    }
}
