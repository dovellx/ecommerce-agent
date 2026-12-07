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
public class CsQualitySessionItemResp {

    private String sessionUuid;

    private String customerUuid;

    private String customerNickname;

    private String buyerId;

    private String title;

    private String status;

    private String intentCategory;

    private String skillGroup;

    private Integer csatScore;

    private String csatComment;

    private Integer firstResponseMs;

    private int messageCount;

    private int dislikeCount;

    private int kbMissedCount;

    private Double minKbScore;

    private String handoffReason;

    private String aiSummary;

    private LocalDateTime lastMessageTime;

    private LocalDateTime createTime;
}
