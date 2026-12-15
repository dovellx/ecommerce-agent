package com.moyz.adi.common.memory.longterm;

import lombok.Data;

/**
 * Snapshot of {@code cs_memory_extract_job}. Callers treat it as read-only;
 * mutations go through {@link MemoryExtractJobStore}.
 */
@Data
public class MemoryExtractJobState {

    private Long sourceMsgId;
    private Long customerId;
    private Long botId;
    private String status;
    private String extractJson;
    private String actionsJson;
    private boolean semanticApplied;
    private String errorMsg;

    public boolean done() {
        return MemoryExtractJobStatus.DONE.equals(status);
    }

    public MemoryExtractJobState copy() {
        MemoryExtractJobState copy = new MemoryExtractJobState();
        copy.sourceMsgId = sourceMsgId;
        copy.customerId = customerId;
        copy.botId = botId;
        copy.status = status;
        copy.extractJson = extractJson;
        copy.actionsJson = actionsJson;
        copy.semanticApplied = semanticApplied;
        copy.errorMsg = errorMsg;
        return copy;
    }
}
