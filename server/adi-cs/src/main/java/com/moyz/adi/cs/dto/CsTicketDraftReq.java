package com.moyz.adi.cs.dto;

import lombok.Data;

@Data
public class CsTicketDraftReq {
    private String category;
    private String priority;
    private String title;
    private String description;
    private String orderNo;
}
