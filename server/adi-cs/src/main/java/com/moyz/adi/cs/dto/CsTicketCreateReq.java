package com.moyz.adi.cs.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CsTicketCreateReq {

    private String sessionUuid;

    private String customerUuid;

    private String orderNo;

    private String afterSaleNo;

    /**
     * CUSTOMER_OFFLINE | AI_ESCALATION | AGENT_TRANSFER
     */
    private String source;

    /**
     * REFUND | EXCHANGE | LOGISTICS | COMPLAINT | INVOICE | OTHER
     */
    private String category;

    /**
     * P1 | P2 | P3 | P4
     */
    private String priority;

    private String title;

    private String description;

    private List<String> attachments;

    private String assigneeUuid;
}
