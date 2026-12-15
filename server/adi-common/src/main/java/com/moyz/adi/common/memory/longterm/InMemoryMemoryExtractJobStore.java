package com.moyz.adi.common.memory.longterm;

import org.apache.commons.lang3.StringUtils;

import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * In-memory {@link MemoryExtractJobStore} for tests. Not a Spring bean.
 * The lock is re-entrant so a callback can update the same job.
 */
public class InMemoryMemoryExtractJobStore implements MemoryExtractJobStore {

    private final ConcurrentHashMap<Long, MemoryExtractJobState> jobs = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Object> locks = new ConcurrentHashMap<>();

    @Override
    public MemoryExtractJobState insertReceived(long sourceMsgId, long customerId, long botId) {
        synchronized (mutex(sourceMsgId)) {
            MemoryExtractJobState existing = jobs.get(sourceMsgId);
            if (existing != null) {
                return existing.copy();
            }
            MemoryExtractJobState created = new MemoryExtractJobState();
            created.setSourceMsgId(sourceMsgId);
            created.setCustomerId(customerId);
            created.setBotId(botId);
            created.setStatus(MemoryExtractJobStatus.RECEIVED);
            created.setExtractJson("");
            created.setActionsJson("");
            created.setErrorMsg("");
            jobs.put(sourceMsgId, created);
            return created.copy();
        }
    }

    @Override
    public Optional<MemoryExtractJobState> findBySourceMsgId(long sourceMsgId) {
        synchronized (mutex(sourceMsgId)) {
            MemoryExtractJobState state = jobs.get(sourceMsgId);
            return state == null ? Optional.empty() : Optional.of(state.copy());
        }
    }

    @Override
    public void saveExtractJsonIfBlank(long sourceMsgId, String extractJson) {
        synchronized (mutex(sourceMsgId)) {
            MemoryExtractJobState state = require(sourceMsgId);
            if (StringUtils.isBlank(state.getExtractJson())) {
                state.setExtractJson(extractJson == null ? "" : extractJson);
            }
        }
    }

    @Override
    public void saveActionsJsonIfBlank(long sourceMsgId, String actionsJson) {
        synchronized (mutex(sourceMsgId)) {
            MemoryExtractJobState state = require(sourceMsgId);
            if (StringUtils.isBlank(state.getActionsJson())) {
                state.setActionsJson(actionsJson == null ? "" : actionsJson);
            }
        }
    }

    @Override
    public void markSemanticApplied(long sourceMsgId) {
        synchronized (mutex(sourceMsgId)) {
            require(sourceMsgId).setSemanticApplied(true);
        }
    }

    @Override
    public void markDone(long sourceMsgId) {
        synchronized (mutex(sourceMsgId)) {
            MemoryExtractJobState state = require(sourceMsgId);
            if (!state.done()) {
                state.setStatus(MemoryExtractJobStatus.DONE);
                state.setErrorMsg("");
            }
        }
    }

    @Override
    public void markFailed(long sourceMsgId, String errorMsg) {
        synchronized (mutex(sourceMsgId)) {
            MemoryExtractJobState state = jobs.get(sourceMsgId);
            if (state == null || state.done()) {
                return;
            }
            state.setStatus(MemoryExtractJobStatus.FAILED);
            state.setErrorMsg(errorMsg == null ? "" : errorMsg);
        }
    }

    @Override
    public void updateError(long sourceMsgId, String errorMsg) {
        synchronized (mutex(sourceMsgId)) {
            MemoryExtractJobState state = jobs.get(sourceMsgId);
            if (state == null || state.done()) {
                return;
            }
            state.setErrorMsg(errorMsg == null ? "" : errorMsg);
        }
    }

    @Override
    public <T> T lock(long sourceMsgId, Function<MemoryExtractJobState, T> action) {
        synchronized (mutex(sourceMsgId)) {
            return action.apply(require(sourceMsgId).copy());
        }
    }

    private MemoryExtractJobState require(long sourceMsgId) {
        MemoryExtractJobState state = jobs.get(sourceMsgId);
        if (state == null) {
            throw new IllegalStateException("buyer memory extract job not found: " + sourceMsgId);
        }
        return state;
    }

    private Object mutex(long sourceMsgId) {
        return locks.computeIfAbsent(sourceMsgId, ignored -> new Object());
    }
}
