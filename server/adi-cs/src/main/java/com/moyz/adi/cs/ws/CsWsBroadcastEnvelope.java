package com.moyz.adi.cs.ws;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Redis Pub/Sub 跨实例广播信封（频道 {@code cs:ws:broadcast}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CsWsBroadcastEnvelope {

    public static final String TARGET_CUSTOMER = "CUSTOMER";
    public static final String TARGET_AGENT = "AGENT";
    public static final String TARGET_ALL_AGENTS = "ALL_AGENTS";

    /**
     * 目标接收类型：CUSTOMER | AGENT | ALL_AGENTS
     */
    private String targetType;

    /**
     * 目标接收者 UUID（customerUuid 或 agentUserUuid；当 targetType=ALL_AGENTS 时为空）
     */
    private String targetUuid;

    /**
     * 实际下行事件帧
     */
    private CsWsFrame frame;
}
