package com.moyz.adi.cs.ws;

import com.moyz.adi.common.util.JsonUtil;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.util.Collection;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 本地实例 WebSocket 连接注册表：支持同一访客或同一坐席多标签页并发在线，并保证单连接并发写安全。
 */
@Slf4j
@Component
public class CsWsSessionRegistry {

    private final ConcurrentHashMap<String, Set<WebSocketSession>> customerSessions = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Set<WebSocketSession>> agentSessions = new ConcurrentHashMap<>();

    public void registerCustomer(String customerUuid, WebSocketSession session) {
        if (StringUtils.isBlank(customerUuid) || session == null) {
            return;
        }
        customerSessions.computeIfAbsent(customerUuid, k -> ConcurrentHashMap.newKeySet()).add(session);
    }

    public void unregisterCustomer(String customerUuid, WebSocketSession session) {
        if (StringUtils.isBlank(customerUuid) || session == null) {
            return;
        }
        customerSessions.computeIfPresent(customerUuid, (k, set) -> {
            set.remove(session);
            return set.isEmpty() ? null : set;
        });
    }

    public void registerAgent(String agentUserUuid, WebSocketSession session) {
        if (StringUtils.isBlank(agentUserUuid) || session == null) {
            return;
        }
        agentSessions.computeIfAbsent(agentUserUuid, k -> ConcurrentHashMap.newKeySet()).add(session);
    }

    public void unregisterAgent(String agentUserUuid, WebSocketSession session) {
        if (StringUtils.isBlank(agentUserUuid) || session == null) {
            return;
        }
        agentSessions.computeIfPresent(agentUserUuid, (k, set) -> {
            set.remove(session);
            return set.isEmpty() ? null : set;
        });
    }

    public boolean isAgentConnectedLocally(String agentUserUuid) {
        Set<WebSocketSession> set = agentSessions.get(agentUserUuid);
        return set != null && set.stream().anyMatch(WebSocketSession::isOpen);
    }

    public int countLocalCustomerSessions() {
        return customerSessions.values().stream().mapToInt(Set::size).sum();
    }

    public int countLocalAgentSessions() {
        return agentSessions.values().stream().mapToInt(Set::size).sum();
    }

    public void deliverToCustomer(String customerUuid, CsWsFrame frame) {
        if (StringUtils.isBlank(customerUuid) || frame == null) {
            return;
        }
        deliverToSessions(customerSessions.getOrDefault(customerUuid, Collections.emptySet()), frame);
    }

    public void deliverToAgent(String agentUserUuid, CsWsFrame frame) {
        if (StringUtils.isBlank(agentUserUuid) || frame == null) {
            return;
        }
        deliverToSessions(agentSessions.getOrDefault(agentUserUuid, Collections.emptySet()), frame);
    }

    public void deliverToAllAgents(CsWsFrame frame) {
        if (frame == null) {
            return;
        }
        String payload = JsonUtil.toJson(frame);
        for (Set<WebSocketSession> sessions : agentSessions.values()) {
            deliverRawToSessions(sessions, payload);
        }
    }

    public void sendDirect(WebSocketSession session, CsWsFrame frame) {
        if (session == null || !session.isOpen() || frame == null) {
            return;
        }
        sendRaw(session, JsonUtil.toJson(frame));
    }

    private void deliverToSessions(Collection<WebSocketSession> sessions, CsWsFrame frame) {
        if (sessions == null || sessions.isEmpty()) {
            return;
        }
        deliverRawToSessions(sessions, JsonUtil.toJson(frame));
    }

    private void deliverRawToSessions(Collection<WebSocketSession> sessions, String payload) {
        for (WebSocketSession session : sessions) {
            sendRaw(session, payload);
        }
    }

    private void sendRaw(WebSocketSession session, String payload) {
        if (session == null || !session.isOpen()) {
            return;
        }
        synchronized (session) {
            if (!session.isOpen()) {
                return;
            }
            try {
                session.sendMessage(new TextMessage(payload));
            } catch (IOException | IllegalStateException e) {
                log.debug("Failed to push WS frame to session {}: {}", session.getId(), e.getMessage());
            }
        }
    }
}
