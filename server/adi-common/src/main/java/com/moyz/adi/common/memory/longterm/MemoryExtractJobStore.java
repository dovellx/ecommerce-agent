package com.moyz.adi.common.memory.longterm;

import java.util.Optional;
import java.util.function.Function;

/**
 * Persistence for the buyer-message extraction job. Implemented in {@code adi-cs}
 * so {@code adi-common} does not take a Kafka dependency. The synchronous
 * {@code LongTermMemoryService#add} path and the Kafka consumer share one store.
 */
public interface MemoryExtractJobStore {

    /**
     * Insert a RECEIVED row, or return the existing row when {@code sourceMsgId} already exists.
     */
    MemoryExtractJobState insertReceived(long sourceMsgId, long customerId, long botId);

    Optional<MemoryExtractJobState> findBySourceMsgId(long sourceMsgId);

    /**
     * Write the first-model JSON only while the column is still blank.
     */
    void saveExtractJsonIfBlank(long sourceMsgId, String extractJson);

    /**
     * Write the second-model checkpoint only while the column is still blank.
     */
    void saveActionsJsonIfBlank(long sourceMsgId, String actionsJson);

    void markSemanticApplied(long sourceMsgId);

    void markDone(long sourceMsgId);

    /**
     * Mark FAILED unless the job is already DONE. No-op when the row does not exist.
     */
    void markFailed(long sourceMsgId, String errorMsg);

    /**
     * Record the latest failure without changing a DONE job. No-op when the row does not exist.
     */
    void updateError(long sourceMsgId, String errorMsg);

    /**
     * Run {@code action} while holding the job row lock, inside one database transaction.
     * The snapshot is the row state at lock acquisition.
     */
    <T> T lock(long sourceMsgId, Function<MemoryExtractJobState, T> action);
}
