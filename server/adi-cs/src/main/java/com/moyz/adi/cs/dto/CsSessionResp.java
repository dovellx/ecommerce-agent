package com.moyz.adi.cs.dto;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 客服会话对外响应对象（严格仅暴露 uuid，不暴露数据库自增 id）。
 */
@Data
public class CsSessionResp {
    private String uuid;
    private String botUuid;
    private String botName;
    private String customerUuid;
    private String title;
    private String status;
    private String skillGroup;
    private String assignedAgentUuid;
    private String intentCategory;
    private String contextProductUuid;
    private String contextOrderNo;
    private String aiSummary;
    private String handoffReason;
    private Integer csatScore;
    private String csatComment;
    private Integer firstResponseMs;
    private LocalDateTime lastMessageTime;
    private LocalDateTime closedAt;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
