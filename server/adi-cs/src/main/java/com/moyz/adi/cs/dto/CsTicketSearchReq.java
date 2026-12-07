package com.moyz.adi.cs.dto;

import lombok.Data;

@Data
public class CsTicketSearchReq {

    private String status;

    private String priority;

    private String category;

    private String source;

    private String assigneeUuid;

    private String buyerId;

    private Boolean slaBreached;

    private String keyword;
}
