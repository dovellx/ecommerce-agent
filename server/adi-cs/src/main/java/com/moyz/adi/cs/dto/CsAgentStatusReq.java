package com.moyz.adi.cs.dto;

import lombok.Data;

import java.util.List;

@Data
public class CsAgentStatusReq {
    private String workStatus;
    private List<String> skillGroups;
    private Integer maxConcurrent;
}
