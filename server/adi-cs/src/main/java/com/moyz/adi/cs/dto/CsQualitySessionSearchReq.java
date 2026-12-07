package com.moyz.adi.cs.dto;

import lombok.Data;

@Data
public class CsQualitySessionSearchReq {

    /**
     * ALL | LOW_CSAT | DISLIKED | LOW_CONFIDENCE | KB_MISSED
     */
    private String filterType;

    private String intentCategory;

    private String status;

    private String keyword;

    private Integer days;
}
