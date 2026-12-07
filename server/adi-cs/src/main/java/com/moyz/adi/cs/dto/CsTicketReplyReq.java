package com.moyz.adi.cs.dto;

import lombok.Data;

import java.util.List;

@Data
public class CsTicketReplyReq {

    private String content;

    private List<String> attachments;
}
