package com.moyz.adi.cs.dto;

import lombok.Data;

@Data
public class CsQuickReplySaveReq {
    private String uuid;
    private String category;
    private String shortcut;
    private String title;
    private String content;
    private String scope;
}
