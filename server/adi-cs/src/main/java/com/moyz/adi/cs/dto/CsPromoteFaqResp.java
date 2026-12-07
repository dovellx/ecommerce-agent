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
public class CsPromoteFaqResp {

    private String kbUuid;

    private String kbTitle;

    private String docUuid;

    private String docTitle;

    private String answerSegmentUuid;

    private List<String> questionUuids;

    private boolean indexingTriggered;

    private String message;
}
