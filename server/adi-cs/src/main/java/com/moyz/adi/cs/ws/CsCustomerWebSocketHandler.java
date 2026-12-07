package com.moyz.adi.cs.ws;

import com.moyz.adi.common.util.JsonUtil;
import com.moyz.adi.cs.action.CsActionConfirmReq;
import com.moyz.adi.cs.action.CsActionConfirmResp;
import com.moyz.adi.cs.action.CsActionConfirmService;
import com.moyz.adi.cs.auth.CsVisitorContext;
import com.moyz.adi.cs.auth.CsVisitorPrincipal;
import com.moyz.adi.cs.dto.CsChatTurnResp;
import com.moyz.adi.cs.dto.CsMessageResp;
import com.moyz.adi.cs.dto.CsMessageSendReq;
import com.moyz.adi.cs.dto.CsQueueStatusResp;
import com.moyz.adi.cs.engine.CsHybridOrchestrator;
import com.moyz.adi.cs.entity.CsSession;
import com.moyz.adi.cs.enums.CsMessageTypeEnum;
import com.moyz.adi.cs.enums.CsSessionStatusEnum;
import com.moyz.adi.cs.service.CsHandoffQueueService;
import com.moyz.adi.cs.service.CsSessionService;
import com.moyz.adi.cs.service.CsVisitorAuthService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * C 端买家/访客 WebSocket 处理器（{@code /ws/customer}）。
 * <p>
 * 支持上行事件：{@code PING}、{@code SEND_MSG}、{@code CONFIRM_ACTION}、{@code REQUEST_HANDOFF}、{@code TYPING}。
 * </p>
 */
@Slf4j
@Component
public class CsCustomerWebSocketHandler extends TextWebSocketHandler {

    private static final int STREAM_CHUNK_SIZE = 18;

    @Resource
    private CsWsSessionRegistry sessionRegistry;

    @Resource
    private CsWsRedisBroadcaster wsBroadcaster;

    @Resource
    private CsVisitorAuthService csVisitorAuthService;

    @Resource
    private CsSessionService csSessionService;

    @Resource
    private CsHybridOrchestrator csHybridOrchestrator;

    @Resource
    private CsHandoffQueueService csHandoffQueueService;

    @Resource
    private CsActionConfirmService csActionConfirmService;

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        String customerUuid = getCustomerUuid(session);
        if (StringUtils.isBlank(customerUuid)) {
            closeQuietly(session, CloseStatus.NOT_ACCEPTABLE);
            return;
        }
        sessionRegistry.registerCustomer(customerUuid, session);
        sessionRegistry.sendDirect(session, CsWsFrame.of(CsWsEventType.CONNECTED, null, Map.of(
                "role", CsWsBroadcastEnvelope.TARGET_CUSTOMER,
                "principalUuid", customerUuid,
                "serverTime", System.currentTimeMillis()
        )));
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        String customerUuid = getCustomerUuid(session);
        if (StringUtils.isNotBlank(customerUuid)) {
            sessionRegistry.unregisterCustomer(customerUuid, session);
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

        if (CsWsEventType.PING.equals(event)) {
            sessionRegistry.sendDirect(session, CsWsFrame.of(CsWsEventType.PONG, requestId, null,
                    Map.of("serverTime", System.currentTimeMillis())));
            return;
        }

        CsVisitorPrincipal principal = resolveFreshPrincipal(session);
        if (principal == null) {
            sendError(session, requestId, sessionUuid, "A_USER_NOT_AUTH", "访客会话令牌已失效，请重新连接");
            return;
        }

        switch (event) {
            case CsWsEventType.SEND_MSG -> handleSendMsg(session, principal, requestId, sessionUuid, data);
            case CsWsEventType.CONFIRM_ACTION -> handleConfirmAction(session, principal, requestId, sessionUuid, data);
            case CsWsEventType.REQUEST_HANDOFF -> handleRequestHandoff(session, principal, requestId, sessionUuid, data);
            case CsWsEventType.TYPING -> handleTyping(principal, sessionUuid, data);
            default -> sendError(session, requestId, sessionUuid, "A_PARAMS_ERROR", "不支持的上行事件类型: " + event);
        }
    }

    private void handleSendMsg(WebSocketSession wsSession,
                               CsVisitorPrincipal principal,
                               String requestId,
                               String frameSessionUuid,
                               JsonNode data) {
        String sessionUuid = StringUtils.defaultIfBlank(frameSessionUuid, data.path("sessionUuid").asText(""));
        if (StringUtils.isBlank(sessionUuid)) {
            sendError(wsSession, requestId, null, "A_PARAMS_ERROR", "sessionUuid 不能为空");
            return;
        }
        CsMessageSendReq req = new CsMessageSendReq();
        req.setMsgType(data.path("msgType").asText("TEXT"));
        req.setContent(data.path("content").asText(""));
        if (data.has("payload") && !data.get("payload").isNull()) {
            req.setPayload(data.get("payload"));
        }
        if (data.has("images") && data.get("images").isArray()) {
            List<String> imgs = new ArrayList<>();
            data.get("images").forEach(n -> {
                if (n != null && !n.isNull() && StringUtils.isNotBlank(n.asText())) {
                    imgs.add(n.asText().trim());
                }
            });
            req.setImages(imgs);
        }
        req.setContextProductUuid(data.path("contextProductUuid").asText(""));
        req.setContextOrderNo(data.path("contextOrderNo").asText(""));

        CompletableFuture.runAsync(() -> {
            CsVisitorContext.setCurrentVisitor(principal);
            try {
                CsChatTurnResp turn = csHybridOrchestrator.handleCustomerTurn(sessionUuid, req);
                // Echo customer message as MSG_NEW
                wsBroadcaster.sendToCustomer(principal.getCustomerUuid(),
                        CsWsFrame.of(CsWsEventType.MSG_NEW, requestId, sessionUuid,
                                Map.of("message", turn.getCustomerMessage())));

                // Stream primary AI text reply chunks if AI replied
                if (turn.getReplyMessages() != null && !turn.getReplyMessages().isEmpty()) {
                    CsMessageResp primaryText = turn.getReplyMessages().stream()
                            .filter(m -> CsMessageTypeEnum.TEXT.getValue().equals(m.getMsgType()))
                            .findFirst()
                            .orElse(null);
                    if (primaryText != null && StringUtils.isNotBlank(primaryText.getContent())) {
                        streamTextChunks(principal.getCustomerUuid(), requestId, sessionUuid, primaryText.getUuid(), primaryText.getContent());
                    }
                    wsBroadcaster.sendToCustomer(principal.getCustomerUuid(),
                            CsWsFrame.of(CsWsEventType.AI_STREAM_DONE, requestId, sessionUuid, turn));
                }
            } catch (Exception e) {
                log.warn("WS customer SEND_MSG failed, sessionUuid={}: {}", sessionUuid, e.getMessage());
                sendError(wsSession, requestId, sessionUuid, "B_CS_SEND_FAILED", e.getMessage());
            } finally {
                CsVisitorContext.clear();
            }
        });
    }

    private void streamTextChunks(String customerUuid, String requestId, String sessionUuid, String messageUuid, String fullText) {
        int len = fullText.length();
        int seq = 0;
        for (int i = 0; i < len; i += STREAM_CHUNK_SIZE) {
            String chunk = fullText.substring(i, Math.min(len, i + STREAM_CHUNK_SIZE));
            Map<String, Object> chunkData = new LinkedHashMap<>();
            chunkData.put("messageUuid", messageUuid);
            chunkData.put("chunk", chunk);
            chunkData.put("seq", seq++);
            wsBroadcaster.sendToCustomer(customerUuid,
                    CsWsFrame.of(CsWsEventType.AI_STREAM_CHUNK, requestId, sessionUuid, chunkData));
        }
    }

    private void handleConfirmAction(WebSocketSession wsSession,
                                     CsVisitorPrincipal principal,
                                     String requestId,
                                     String frameSessionUuid,
                                     JsonNode data) {
        CsActionConfirmReq req = new CsActionConfirmReq();
        req.setActionToken(data.path("actionToken").asText(""));
        req.setDecision(data.path("decision").asText("CONFIRM"));
        CsVisitorContext.setCurrentVisitor(principal);
        try {
            CsActionConfirmResp resp = csActionConfirmService.confirmAction(req);
            String targetSessionUuid = StringUtils.defaultIfBlank(resp.getSessionUuid(), frameSessionUuid);
            if (resp.getSystemMessage() != null) {
                CsWsFrame frame = CsWsFrame.of(CsWsEventType.MSG_NEW, requestId, targetSessionUuid,
                        Map.of("message", resp.getSystemMessage(), "actionResult", resp));
                wsBroadcaster.sendToCustomer(principal.getCustomerUuid(), frame);
                if (StringUtils.isNotBlank(targetSessionUuid)) {
                    CsSession s = csSessionService.requireOwnedSession(targetSessionUuid);
                    if (StringUtils.isNotBlank(s.getAssignedAgentUuid())) {
                        wsBroadcaster.sendToAgent(s.getAssignedAgentUuid(), frame);
                    }
                }
            }
        } catch (Exception e) {
            sendError(wsSession, requestId, frameSessionUuid, "B_ACTION_CONFIRM_FAILED", e.getMessage());
        } finally {
            CsVisitorContext.clear();
        }
    }

    private void handleRequestHandoff(WebSocketSession wsSession,
                                      CsVisitorPrincipal principal,
                                      String requestId,
                                      String frameSessionUuid,
                                      JsonNode data) {
        String sessionUuid = StringUtils.defaultIfBlank(frameSessionUuid, data.path("sessionUuid").asText(""));
        String action = data.path("action").asText("REQUEST").trim().toUpperCase();
        CsVisitorContext.setCurrentVisitor(principal);
        try {
            CsSession session = csSessionService.requireOwnedSession(sessionUuid);
            if ("CANCEL".equals(action)) {
                csHandoffQueueService.cancelQueueForCustomer(session);
                wsBroadcaster.sendToCustomer(principal.getCustomerUuid(),
                        CsWsFrame.of(CsWsEventType.SESSION_RELEASED, requestId, sessionUuid,
                                Map.of("sessionUuid", sessionUuid, "status", CsSessionStatusEnum.AI_SERVING.getValue())));
            } else {
                String skillGroup = data.path("skillGroup").asText("");
                String reason = data.path("reason").asText("EXPLICIT_REQUEST");
                CsQueueStatusResp status = csHandoffQueueService.requestHandoff(session, skillGroup, reason);
                if (CsSessionStatusEnum.QUEUING.getValue().equals(status.getStatus())) {
                    wsBroadcaster.sendToCustomer(principal.getCustomerUuid(),
                            CsWsFrame.of(CsWsEventType.QUEUE_POSITION, requestId, sessionUuid, status));
                }
            }
        } catch (Exception e) {
            sendError(wsSession, requestId, sessionUuid, "B_HANDOFF_FAILED", e.getMessage());
        } finally {
            CsVisitorContext.clear();
        }
    }

    private void handleTyping(CsVisitorPrincipal principal, String frameSessionUuid, JsonNode data) {
        String sessionUuid = StringUtils.defaultIfBlank(frameSessionUuid, data.path("sessionUuid").asText(""));
        if (StringUtils.isBlank(sessionUuid)) {
            return;
        }
        boolean isTyping = data.path("isTyping").asBoolean(true);
        CsVisitorContext.setCurrentVisitor(principal);
        try {
            CsSession session = csSessionService.requireOwnedSession(sessionUuid);
            if (StringUtils.isNotBlank(session.getAssignedAgentUuid())) {
                wsBroadcaster.sendToAgent(session.getAssignedAgentUuid(),
                        CsWsFrame.of(CsWsEventType.TYPING, sessionUuid, Map.of(
                                "sessionUuid", sessionUuid,
                                "senderType", "CUSTOMER",
                                "senderUuid", principal.getCustomerUuid(),
                                "isTyping", isTyping
                        )));
            }
        } catch (Exception e) {
            log.debug("Ignored customer typing frame: {}", e.getMessage());
        } finally {
            CsVisitorContext.clear();
        }
    }

    private CsVisitorPrincipal resolveFreshPrincipal(WebSocketSession session) {
        Object tokenObj = session.getAttributes().get(CsWsHandshakeInterceptor.ATTR_VISITOR_TOKEN);
        if (tokenObj instanceof String token && StringUtils.isNotBlank(token)) {
            return csVisitorAuthService.authenticate(token);
        }
        return null;
    }

    private String getCustomerUuid(WebSocketSession session) {
        Object val = session.getAttributes().get(CsWsHandshakeInterceptor.ATTR_CUSTOMER_UUID);
        return val instanceof String s ? s : null;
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
