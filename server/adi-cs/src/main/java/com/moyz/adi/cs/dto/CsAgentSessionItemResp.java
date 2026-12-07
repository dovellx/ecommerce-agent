package com.moyz.adi.cs.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 坐席工作台左侧会话列表项（接待中会话 / 排队池项，严格无数据库自增 id）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CsAgentSessionItemResp {
    private String uuid;
    private String title;
    private String status;
    private String skillGroup;
    private String assignedAgentUuid;
    private String assignedAgentName;
    private String customerUuid;
    private String customerNickname;
    private String externalBuyerId;
    private String vipLevel;
    private String channel;
    private String intentCategory;
    private String handoffReason;
    private String aiSummary;
    private String contextProductUuid;
    private String contextOrderNo;
    private String lastMessagePreview;
    private LocalDateTime lastMessageTime;
    private long waitingSeconds;
    private int queuePosition;
    private LocalDateTime createTime;
}
