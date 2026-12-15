package com.moyz.adi.cs.memory;

import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.moyz.adi.common.memory.longterm.MemoryExtractJobState;
import com.moyz.adi.common.memory.longterm.MemoryExtractJobStatus;
import com.moyz.adi.common.memory.longterm.MemoryExtractJobStore;
import com.moyz.adi.common.util.UuidUtil;
import com.moyz.adi.cs.entity.CsMemoryExtractJob;
import com.moyz.adi.cs.mapper.CsMemoryExtractJobMapper;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.function.Function;

/**
 * Buyer-message extraction job. Shared by the in-process async path and the Kafka consumer.
 */
@Service
public class CsMemoryExtractJobService extends ServiceImpl<CsMemoryExtractJobMapper, CsMemoryExtractJob>
        implements MemoryExtractJobStore {

    @Override
    public MemoryExtractJobState insertReceived(long sourceMsgId, long customerId, long botId) {
        baseMapper.insertIgnore(UuidUtil.createShort(), sourceMsgId, customerId, botId);
        return toState(requireRow(sourceMsgId));
    }

    @Override
    public Optional<MemoryExtractJobState> findBySourceMsgId(long sourceMsgId) {
        CsMemoryExtractJob row = baseMapper.selectBySourceMsgId(sourceMsgId);
        return row == null ? Optional.empty() : Optional.of(toState(row));
    }

    @Override
    public void saveExtractJsonIfBlank(long sourceMsgId, String extractJson) {
        baseMapper.saveExtractJsonIfBlank(sourceMsgId, extractJson == null ? "" : extractJson);
    }

    @Override
    public void saveActionsJsonIfBlank(long sourceMsgId, String actionsJson) {
        baseMapper.saveActionsJsonIfBlank(sourceMsgId, actionsJson == null ? "" : actionsJson);
    }

    @Override
    public void markSemanticApplied(long sourceMsgId) {
        lambdaUpdate()
                .set(CsMemoryExtractJob::getSemanticApplied, true)
                .eq(CsMemoryExtractJob::getSourceMsgId, sourceMsgId)
                .eq(CsMemoryExtractJob::getIsDeleted, false)
                .update();
    }

    @Override
    public void markDone(long sourceMsgId) {
        lambdaUpdate()
                .set(CsMemoryExtractJob::getStatus, MemoryExtractJobStatus.DONE)
                .set(CsMemoryExtractJob::getErrorMsg, "")
                .eq(CsMemoryExtractJob::getSourceMsgId, sourceMsgId)
                .eq(CsMemoryExtractJob::getIsDeleted, false)
                .ne(CsMemoryExtractJob::getStatus, MemoryExtractJobStatus.DONE)
                .update();
    }

    @Override
    public void markFailed(long sourceMsgId, String errorMsg) {
        lambdaUpdate()
                .set(CsMemoryExtractJob::getStatus, MemoryExtractJobStatus.FAILED)
                .set(CsMemoryExtractJob::getErrorMsg, limit(errorMsg))
                .eq(CsMemoryExtractJob::getSourceMsgId, sourceMsgId)
                .eq(CsMemoryExtractJob::getIsDeleted, false)
                .ne(CsMemoryExtractJob::getStatus, MemoryExtractJobStatus.DONE)
                .update();
    }

    @Override
    public void updateError(long sourceMsgId, String errorMsg) {
        lambdaUpdate()
                .set(CsMemoryExtractJob::getErrorMsg, limit(errorMsg))
                .eq(CsMemoryExtractJob::getSourceMsgId, sourceMsgId)
                .eq(CsMemoryExtractJob::getIsDeleted, false)
                .ne(CsMemoryExtractJob::getStatus, MemoryExtractJobStatus.DONE)
                .update();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public <T> T lock(long sourceMsgId, Function<MemoryExtractJobState, T> action) {
        CsMemoryExtractJob row = baseMapper.selectForUpdate(sourceMsgId);
        if (row == null) {
            throw new IllegalStateException("buyer memory extract job not found: " + sourceMsgId);
        }
        return action.apply(toState(row));
    }

    private CsMemoryExtractJob requireRow(long sourceMsgId) {
        CsMemoryExtractJob row = baseMapper.selectBySourceMsgId(sourceMsgId);
        if (row == null) {
            throw new IllegalStateException("buyer memory extract job not found: " + sourceMsgId);
        }
        return row;
    }

    private MemoryExtractJobState toState(CsMemoryExtractJob row) {
        MemoryExtractJobState state = new MemoryExtractJobState();
        state.setSourceMsgId(row.getSourceMsgId());
        state.setCustomerId(row.getCustomerId());
        state.setBotId(row.getBotId());
        state.setStatus(row.getStatus());
        state.setExtractJson(row.getExtractJson());
        state.setActionsJson(row.getActionsJson());
        state.setSemanticApplied(Boolean.TRUE.equals(row.getSemanticApplied()));
        state.setErrorMsg(row.getErrorMsg());
        return state;
    }

    private String limit(String errorMsg) {
        if (StringUtils.isBlank(errorMsg)) {
            return "";
        }
        String flat = errorMsg.replace('\n', ' ');
        return flat.length() <= 1000 ? flat : flat.substring(0, 1000);
    }
}
