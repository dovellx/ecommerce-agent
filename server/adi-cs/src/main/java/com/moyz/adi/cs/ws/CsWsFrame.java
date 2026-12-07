package com.moyz.adi.cs.ws;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 统一 WebSocket 实时事件帧协议（严格不暴露任何数据库自增 id）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CsWsFrame {

    /**
     * 事件类型，见 {@link CsWsEventType}
     */
    private String event;

    /**
     * 可选客户端请求关联 ID（用于回执/错误关联）
     */
    private String requestId;

    /**
     * 关联会话 UUID（UUIDv7 32位；非会话级事件可为 null）
     */
    private String sessionUuid;

    /**
     * 服务端毫秒时间戳
     */
    private long timestamp;

    /**
     * 事件业务载荷（JSON 对象或 DTO）
     */
    private Object data;

    public static CsWsFrame of(String event, String sessionUuid, Object data) {
        return CsWsFrame.builder()
                .event(event)
                .sessionUuid(sessionUuid)
                .timestamp(System.currentTimeMillis())
                .data(data)
                .build();
    }

    public static CsWsFrame of(String event, String requestId, String sessionUuid, Object data) {
        return CsWsFrame.builder()
                .event(event)
                .requestId(requestId)
                .sessionUuid(sessionUuid)
                .timestamp(System.currentTimeMillis())
                .data(data)
                .build();
    }
}
