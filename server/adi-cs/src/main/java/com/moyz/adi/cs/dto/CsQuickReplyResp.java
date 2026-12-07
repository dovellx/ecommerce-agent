package com.moyz.adi.cs.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CsQuickReplyResp {
    private String uuid;
    private String category;
    private String shortcut;
    private String title;
    private String content;
    private String scope;
    private String ownerUserUuid;
    private Integer useCount;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
