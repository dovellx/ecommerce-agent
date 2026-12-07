package com.moyz.adi.cs.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CsTicketResp {

    private String uuid;

    private String ticketNo;

    private String sessionUuid;

    private String customerUuid;

    private String customerNickname;

    private String buyerId;

    private String orderNo;

    private String afterSaleNo;

    private String source;

    private String sourceLabel;

    private String category;

    private String categoryLabel;

    private String priority;

    private String status;

    private String statusLabel;

    private String title;

    private String description;

    private List<String> attachments;

    private String assigneeUuid;

    private String assigneeName;

    private LocalDateTime slaDeadline;

    private Boolean slaBreached;

    private Boolean slaWarning;

    private Long slaRemainingMinutes;

    private LocalDateTime slaWarnedAt;

    private String resolution;

    private LocalDateTime resolvedAt;

    private LocalDateTime closedAt;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
