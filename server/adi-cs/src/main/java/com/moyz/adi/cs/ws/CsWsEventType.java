package com.moyz.adi.cs.ws;

/**
 * 冻结的客服 WebSocket 事件帧类型（Phase 4 Contract Registry 2.6）。
 */
public final class CsWsEventType {

    private CsWsEventType() {
    }

    // ==================== 下行事件（Server -> Client） ====================
    public static final String CONNECTED = "CONNECTED";
    public static final String PONG = "PONG";
    public static final String AI_STREAM_CHUNK = "AI_STREAM_CHUNK";
    public static final String AI_STREAM_DONE = "AI_STREAM_DONE";
    public static final String MSG_NEW = "MSG_NEW";
    public static final String QUEUE_POSITION = "QUEUE_POSITION";
    public static final String SESSION_ASSIGNED = "SESSION_ASSIGNED";
    public static final String SESSION_RELEASED = "SESSION_RELEASED";
    public static final String SESSION_CLOSED = "SESSION_CLOSED";
    public static final String COPILOT_SUGGESTION = "COPILOT_SUGGESTION";
    public static final String QUEUE_UPDATED = "QUEUE_UPDATED";
    public static final String AGENT_STATUS_UPDATED = "AGENT_STATUS_UPDATED";
    public static final String TICKET_UPDATED = "TICKET_UPDATED";
    public static final String TICKET_SLA_ALERT = "TICKET_SLA_ALERT";
    public static final String ERROR = "ERROR";

    // ==================== 上行事件（Client -> Server） ====================
    public static final String PING = "PING";
    public static final String SEND_MSG = "SEND_MSG";
    public static final String CONFIRM_ACTION = "CONFIRM_ACTION";
    public static final String REQUEST_HANDOFF = "REQUEST_HANDOFF";
    public static final String AGENT_STATUS_CHANGE = "AGENT_STATUS_CHANGE";

    // ==================== 双向事件 ====================
    public static final String TYPING = "TYPING";
}
