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
public class CsMissedQuestionClusterResp {

    private String clusterKey;

    private String question;

    private int occurrenceCount;

    private int dislikeCount;

    private int missedCount;

    private int lowConfidenceCount;

    private double avgKbScore;

    private String sampleSessionUuid;

    private String sampleCustomerMessageUuid;

    private String sampleAiMessageUuid;

    private String sampleAiReply;

    private String sampleAgentReply;

    private boolean alreadyPromoted;

    private LocalDateTime lastSeenAt;
}
