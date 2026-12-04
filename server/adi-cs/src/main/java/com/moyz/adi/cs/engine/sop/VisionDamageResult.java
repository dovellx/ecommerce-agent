package com.moyz.adi.cs.engine.sop;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 售后多模态看图定损/核验结果。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class VisionDamageResult {
    private boolean analyzed;
    private boolean visionModelUsed;
    private String visionModelName;
    private boolean damageDetected;
    /**
     * DAMAGED_PACKAGING | DAMAGED_PRODUCT | WRONG_ITEM | FRESH_SPOILED | WAYBILL_ONLY | UNCLEAR
     */
    private String issueType;
    /**
     * LOW | MEDIUM | HIGH
     */
    private String severity;
    private String summary;
    private String recommendedAction;
}
