package com.moyz.adi.cs.ws;

import com.moyz.adi.common.cosntant.RedisKeyConstant;
import com.moyz.adi.common.util.JsonUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/**
 * 基于 Redis Pub/Sub（{@code cs:ws:broadcast}）的跨实例 WebSocket 事件总线。
 * <p>
 * 写入方统一调用 {@code sendToCustomer / sendToAgent / broadcastToAllAgents} 发布信封至 Redis；
 * 各实例通过 {@link MessageListener#onMessage(Message, byte[])} 订阅回调并投递给本机活跃连接。
 * </p>
 */
@Slf4j
@Component
public class CsWsRedisBroadcaster implements MessageListener {

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Resource
    private CsWsSessionRegistry sessionRegistry;

    public void sendToCustomer(String customerUuid, CsWsFrame frame) {
        if (StringUtils.isBlank(customerUuid) || frame == null) {
            return;
        }
        publish(CsWsBroadcastEnvelope.builder()
                .targetType(CsWsBroadcastEnvelope.TARGET_CUSTOMER)
                .targetUuid(customerUuid)
                .frame(frame)
                .build());
    }

    public void sendToAgent(String agentUserUuid, CsWsFrame frame) {
        if (StringUtils.isBlank(agentUserUuid) || frame == null) {
            return;
        }
        publish(CsWsBroadcastEnvelope.builder()
                .targetType(CsWsBroadcastEnvelope.TARGET_AGENT)
                .targetUuid(agentUserUuid)
                .frame(frame)
                .build());
    }

    public void broadcastToAllAgents(CsWsFrame frame) {
        if (frame == null) {
            return;
        }
        publish(CsWsBroadcastEnvelope.builder()
                .targetType(CsWsBroadcastEnvelope.TARGET_ALL_AGENTS)
                .targetUuid("")
                .frame(frame)
                .build());
    }

    public void publish(CsWsBroadcastEnvelope envelope) {
        if (envelope == null || envelope.getFrame() == null) {
            return;
        }
        if (stringRedisTemplate != null) {
            try {
                stringRedisTemplate.convertAndSend(RedisKeyConstant.CS_WS_BROADCAST, JsonUtil.toJson(envelope));
                return;
            } catch (Exception e) {
                log.warn("Redis Pub/Sub publish failed, falling back to local WS delivery: {}", e.getMessage());
            }
        }
        deliverLocally(envelope);
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        if (message == null || message.getBody() == null) {
            return;
        }
        String raw = new String(message.getBody(), StandardCharsets.UTF_8);
        handleRawEnvelope(raw);
    }

    public void handleRawEnvelope(String rawJson) {
        if (StringUtils.isBlank(rawJson)) {
            return;
        }
        try {
            CsWsBroadcastEnvelope envelope = JsonUtil.fromJson(rawJson, CsWsBroadcastEnvelope.class);
            if (envelope == null || envelope.getFrame() == null) {
                return;
            }
            deliverLocally(envelope);
        } catch (Exception e) {
            log.warn("Failed to decode WS broadcast envelope: {}", e.getMessage());
        }
    }

    public void deliverLocally(CsWsBroadcastEnvelope envelope) {
        if (sessionRegistry == null || envelope == null || envelope.getFrame() == null) {
            return;
        }
        String targetType = StringUtils.trimToEmpty(envelope.getTargetType());
        switch (targetType) {
            case CsWsBroadcastEnvelope.TARGET_CUSTOMER ->
                    sessionRegistry.deliverToCustomer(envelope.getTargetUuid(), envelope.getFrame());
            case CsWsBroadcastEnvelope.TARGET_AGENT ->
                    sessionRegistry.deliverToAgent(envelope.getTargetUuid(), envelope.getFrame());
            case CsWsBroadcastEnvelope.TARGET_ALL_AGENTS ->
                    sessionRegistry.deliverToAllAgents(envelope.getFrame());
            default -> log.debug("Ignored unknown WS broadcast targetType: {}", targetType);
        }
    }
}
