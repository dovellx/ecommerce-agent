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
public class CsTicketLogResp {

    private String uuid;

    private String ticketUuid;

    private String operatorType;

    private String operatorUuid;

    private String operatorName;

    private String action;

    private String fromStatus;

    private String toStatus;

    private String content;

    private List<String> attachments;

    private LocalDateTime createTime;
}
