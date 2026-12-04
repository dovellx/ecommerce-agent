package com.moyz.adi.cs.dto;

import lombok.Data;

@Data
public class CsSessionCreateReq {
    private String botUuid;
    private String title;
    private String contextProductUuid;
    private String contextOrderNo;
}
