package com.moyz.adi.common.memory.longterm;

import com.moyz.adi.common.entity.LLMCallRecord;
import com.moyz.adi.common.entity.User;
import com.moyz.adi.common.enums.LLMCallRecordSourceType;
import com.moyz.adi.common.enums.MemoryScopeType;
import com.moyz.adi.common.helper.LLMContext;
import com.moyz.adi.common.languagemodel.AbstractLLMService;
import com.moyz.adi.common.memory.vo.BatchActionMemories;
import com.moyz.adi.common.memory.vo.ExtractedEpisodicEvent;
import com.moyz.adi.common.memory.vo.ExtractedFact;
import com.moyz.adi.common.memory.vo.ExtractedMemories;
import com.moyz.adi.common.memory.vo.MemoryAddParam;
import com.moyz.adi.common.memory.vo.MemoryScope;
import com.moyz.adi.common.service.CharacterMemoryInstructionService;
import com.moyz.adi.common.service.LLMCallRecordService;
import com.moyz.adi.common.service.UserDayCostService;
import com.moyz.adi.common.util.AdiStringUtil;
import com.moyz.adi.common.util.JsonUtil;
import com.moyz.adi.common.util.NumberUtil;
import com.moyz.adi.common.util.UuidUtil;
import com.moyz.adi.common.vo.ChatModelRequest;
import com.moyz.adi.common.vo.SseAskParam;
import dev.langchain4j.model.chat.response.ChatResponse;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.moyz.adi.common.cosntant.AdiConstant.RESPONSE_FORMAT_TYPE_JSON_OBJECT;

/**
 * 长期记忆调度器：已解耦 {@code characterId}，支持按通道独立路由至 {@link MemoryScope}：
 * <ul>
 *   <li>传统角色模式：三通道同属 {@code CHARACTER:characterId}</li>
 *   <li>电商客服模式：语义/情景画像归属 {@code CUSTOMER:customerId}，客服口径指令归属 {@code BOT:botId}</li>
 * </ul>
 */
@Slf4j
@Service
public class LongTermMemoryService {

    @Resource
    private UserDayCostService userDayCostService;
    @Resource
    private LLMCallRecordService llmCallRecordService;
    @Resource
    private SemanticMemoryService semanticMemoryService;
    @Resource
    private EpisodicMemoryService episodicMemoryService;
    @Resource
    private InstructionMemoryService instructionMemoryService;
    @Resource
    private CharacterMemoryInstructionService characterMemoryInstructionService;
    @Resource
    private InstructionMemoryCompressor instructionMemoryCompressor;
    @Resource
    private ObjectProvider<MemoryExtractJobStore> extractJobStore;

    /**
     * Hand the extraction to the shared {@code taskExecutor}. Character chat keeps calling this.
     * Buyer extraction uses the same entry when {@code adi.cs.memory.extract.transport=async}.
     */
    @Async
    public void asyncAdd(MemoryAddParam request) {
        add(request);
    }

    /**
     * Synchronous extraction. The Kafka consumer calls this directly and must not wrap it in {@code @Async}.
     * Buyer turns with {@code skipInstructionExtraction} and a positive {@code sourceMsgId} share
     * {@code cs_memory_extract_job} with the async path. Character chat leaves the flag false and
     * keeps the append-only episodic write.
     */
    public void add(MemoryAddParam request) {
        if (useExtractJob(request)) {
            addWithJob(request);
            return;
        }
        extractOnce(request);
    }

    private boolean useExtractJob(MemoryAddParam request) {
        if (!request.isSkipInstructionExtraction()
                || request.getSourceMsgId() == null
                || request.getSourceMsgId() <= 0) {
            return false;
        }
        MemoryScope scope = request.resolveSemanticScope();
        if (scope == null || scope.getScopeId() == null || scope.getScopeId() <= 0) {
            return false;
        }
        return extractJobStore != null && extractJobStore.getIfAvailable() != null;
    }

    private MemoryExtractJobStore jobStore() {
        return extractJobStore.getIfAvailable();
    }

    private void addWithJob(MemoryAddParam request) {
        long sourceMsgId = request.getSourceMsgId();
        MemoryScope semanticScope = request.resolveSemanticScope();
        MemoryExtractJobState state = jobStore().insertReceived(
                sourceMsgId, semanticScope.getScopeId(), botId(request));
        if (state.done()) {
            log.info("Buyer memory extract already done, sourceMsgId={}", sourceMsgId);
            return;
        }
        try {
            AbstractLLMService llmService = LLMContext.getServiceOrDefault(
                    request.getModelPlatform(), request.getModelName());
            ExtractedMemories extracted = ensureExtracted(request, llmService);
            List<String> facts = memorableFacts(extracted.getSemanticFacts());
            List<ExtractedEpisodicEvent> episodes = memorableEpisodes(extracted.getEpisodicEvents());
            if (facts.isEmpty() && episodes.isEmpty()) {
                jobStore().markDone(sourceMsgId);
                log.info("No memorable info this round, sourceMsgId={}", sourceMsgId);
                return;
            }
            if (!facts.isEmpty() && semanticScope != null) {
                ensureSemantic(request, semanticScope, facts, llmService);
            }
            finishEpisodic(request, episodes);
        } catch (RuntimeException ex) {
            try {
                jobStore().updateError(sourceMsgId, errorText(ex));
            } catch (RuntimeException updateEx) {
                ex.addSuppressed(updateEx);
            }
            throw ex;
        }
    }

    private ExtractedMemories ensureExtracted(MemoryAddParam request, AbstractLLMService llmService) {
        MemoryExtractJobState state = reload(request.getSourceMsgId());
        if (StringUtils.isNotBlank(state.getExtractJson())) {
            return parseExtractedMemories(state.getExtractJson());
        }
        ExtractedMemories extracted = extractFromModel(request, llmService);
        String json = JsonUtil.toJson(extracted);
        if (StringUtils.isBlank(json)) {
            json = JsonUtil.toJson(emptyMemories());
        }
        jobStore().saveExtractJsonIfBlank(request.getSourceMsgId(), json);
        return parseExtractedMemories(reload(request.getSourceMsgId()).getExtractJson());
    }

    private ExtractedMemories extractFromModel(MemoryAddParam request, AbstractLLMService llmService) {
        String inputMessage = toInputMessage(request.getUserMessage(), request.getAssistantMessage());
        long extractionStart = System.currentTimeMillis();
        ChatResponse response = llmService.chat(buildExtractionRequest(request, inputMessage));
        recordLlmCall(request, response, LLMCallRecordSourceType.LONG_TERM_MEMORY_EXTRACTION,
                System.currentTimeMillis() - extractionStart);
        log.info("Fact extraction response: {}", response.aiMessage().text());
        String factResponse = AdiStringUtil.removeCodeBlock(response.aiMessage().text());
        if (StringUtils.isBlank(factResponse)) {
            log.warn("Unable to extract factual information from this content");
            return emptyMemories();
        }
        return parseExtractedMemories(factResponse);
    }

    private void ensureSemantic(MemoryAddParam request, MemoryScope scope, List<String> facts,
                                AbstractLLMService llmService) {
        long sourceMsgId = request.getSourceMsgId();
        MemoryExtractJobState state = reload(sourceMsgId);
        if (state.isSemanticApplied()) {
            return;
        }
        if (StringUtils.isBlank(state.getActionsJson())) {
            MergeCandidates candidates = semanticMemoryService.searchMergeCandidates(facts, scope);
            if (candidates == null || candidates.isEmpty()) {
                log.info("No non-blank fact left to analyze, sourceMsgId={}", sourceMsgId);
                jobStore().markSemanticApplied(sourceMsgId);
                return;
            }
            String analyzePrompt = LongTermMemoryPrompt.buildBatchUpdatePrompt(candidates.factToOldMemoriesForPrompt);
            long analysisStart = System.currentTimeMillis();
            ChatResponse analyzeResp = llmService.chat(buildAnalysisRequest(request, analyzePrompt));
            recordLlmCall(request, analyzeResp, LLMCallRecordSourceType.LONG_TERM_MEMORY_ANALYSIS,
                    System.currentTimeMillis() - analysisStart);
            String resp = analyzeResp.aiMessage().text();
            log.info("Batch memory analysis response: {}", resp);
            BatchActionMemories batchActions = parseBatchActions(AdiStringUtil.removeCodeBlock(resp));
            if (batchActions == null || CollectionUtils.isEmpty(batchActions.getActions())) {
                log.warn("Batch memory analysis returned empty actions, sourceMsgId={}", sourceMsgId);
                batchActions = new BatchActionMemories();
                batchActions.setActions(new ArrayList<>());
            }
            MemoryActionCheckpoint checkpoint = new MemoryActionCheckpoint();
            checkpoint.setActions(batchActions);
            checkpoint.setFactToTmpIdToEmbeddingId(candidates.factToTmpIdToEmbeddingId);
            String json = JsonUtil.toJson(checkpoint);
            if (StringUtils.isBlank(json)) {
                throw new IllegalStateException("cannot serialize memory actions for sourceMsgId=" + sourceMsgId);
            }
            jobStore().saveActionsJsonIfBlank(sourceMsgId, json);
        }
        state = reload(sourceMsgId);
        if (state.isSemanticApplied() || StringUtils.isBlank(state.getActionsJson())) {
            return;
        }
        MemoryActionCheckpoint checkpoint = JsonUtil.fromJson(state.getActionsJson(), MemoryActionCheckpoint.class);
        if (checkpoint == null) {
            throw new IllegalStateException("cannot parse actions_json for sourceMsgId=" + sourceMsgId);
        }
        jobStore().lock(sourceMsgId, locked -> {
            if (locked.isSemanticApplied()) {
                return null;
            }
            if (checkpoint.getActions() != null && CollectionUtils.isNotEmpty(checkpoint.getActions().getActions())) {
                Map<String, Map<String, String>> mapping = checkpoint.getFactToTmpIdToEmbeddingId() == null
                        ? Map.of()
                        : checkpoint.getFactToTmpIdToEmbeddingId();
                semanticMemoryService.applyActions(
                        checkpoint.getActions(), scope, request.resolveOwnerUserId(),
                        new MergeCandidates(Map.of(), mapping));
            }
            jobStore().markSemanticApplied(sourceMsgId);
            return null;
        });
    }

    private void finishEpisodic(MemoryAddParam request, List<ExtractedEpisodicEvent> episodes) {
        long sourceMsgId = request.getSourceMsgId();
        MemoryScope episodicScope = request.resolveEpisodicScope();
        jobStore().lock(sourceMsgId, locked -> {
            if (locked.done()) {
                return null;
            }
            if (episodicScope != null) {
                episodicMemoryService.replaceBySourceMsgId(
                        episodicScope,
                        request.resolveOwnerUserId(),
                        sourceMsgId,
                        episodes,
                        request.isFreeToken());
            }
            jobStore().markDone(sourceMsgId);
            return null;
        });
    }

    private MemoryExtractJobState reload(long sourceMsgId) {
        return jobStore().findBySourceMsgId(sourceMsgId)
                .orElseThrow(() -> new IllegalStateException("buyer memory extract job not found: " + sourceMsgId));
    }

    private long botId(MemoryAddParam request) {
        MemoryScope scope = request.resolveInstructionScope();
        if (scope == null || scope.getScopeType() != MemoryScopeType.BOT
                || scope.getScopeId() == null || scope.getScopeId() <= 0) {
            return 0L;
        }
        return scope.getScopeId();
    }

    private void extractOnce(MemoryAddParam request) {
        MemoryScope semanticScope = request.resolveSemanticScope();
        MemoryScope episodicScope = request.resolveEpisodicScope();
        MemoryScope instructionScope = request.resolveInstructionScope();
        log.info("Converting messages to memory, semanticScope:{}, episodicScope:{}, instructionScope:{}",
                semanticScope, episodicScope, instructionScope);
        String inputMessage = toInputMessage(request.getUserMessage(), request.getAssistantMessage());
        AbstractLLMService llmService = LLMContext.getServiceOrDefault(request.getModelPlatform(), request.getModelName());

        // ===== Stage 1: fact extraction (1 LLM call) =====
        long extractionStart = System.currentTimeMillis();
        ChatResponse response = llmService.chat(buildExtractionRequest(request, inputMessage));
        recordLlmCall(request, response, LLMCallRecordSourceType.LONG_TERM_MEMORY_EXTRACTION,
                System.currentTimeMillis() - extractionStart);

        log.info("Fact extraction response: {}", response.aiMessage().text());
        String factResponse = AdiStringUtil.removeCodeBlock(response.aiMessage().text());
        if (StringUtils.isBlank(factResponse)) {
            log.warn("Unable to extract factual information from this content");
            return;
        }
        ExtractedMemories extracted = parseExtractedMemories(factResponse);
        List<String> facts = extracted.getSemanticFacts() != null
                ? new ArrayList<>(extracted.getSemanticFacts())
                : new ArrayList<>();
        List<ExtractedEpisodicEvent> episodes = extracted.getEpisodicEvents() != null
                ? new ArrayList<>(extracted.getEpisodicEvents())
                : new ArrayList<>();
        List<String> instructions = extracted.getInstructions() != null
                ? new ArrayList<>(extracted.getInstructions())
                : new ArrayList<>();

        if (!episodes.isEmpty() && episodicScope != null) {
            try {
                episodicMemoryService.batchAdd(episodicScope,
                        request.resolveOwnerUserId(),
                        request.getSourceMsgId(),
                        episodes,
                        request.isFreeToken());
            } catch (Exception e) {
                log.error("Failed to add episodic memories for scope={}", episodicScope, e);
            }
        }

        if (CollectionUtils.isEmpty(facts)) {
            if (episodes.isEmpty() && instructions.isEmpty()) {
                log.info("No memorable info this round, skipped");
            }
        } else if (semanticScope != null) {
            dispatchSemantic(request, semanticScope, facts, llmService);
        }

        if (!instructions.isEmpty() && !request.isSkipInstructionExtraction() && instructionScope != null) {
            dispatchInstructions(request, instructionScope, instructions, llmService);
        }
    }

    private void dispatchSemantic(MemoryAddParam request, MemoryScope scope, List<String> facts, AbstractLLMService llmService) {
        MergeCandidates candidates = semanticMemoryService.searchMergeCandidates(facts, scope);
        if (candidates.isEmpty()) {
            log.info("No non-blank fact left to analyze");
            return;
        }

        String analyzePrompt = LongTermMemoryPrompt.buildBatchUpdatePrompt(candidates.factToOldMemoriesForPrompt);
        long analysisStart = System.currentTimeMillis();
        ChatResponse analyzeResp = llmService.chat(buildAnalysisRequest(request, analyzePrompt));
        recordLlmCall(request, analyzeResp, LLMCallRecordSourceType.LONG_TERM_MEMORY_ANALYSIS,
                System.currentTimeMillis() - analysisStart);

        String resp = analyzeResp.aiMessage().text();
        log.info("Batch memory analysis response: {}", resp);
        String analyzedMsg = AdiStringUtil.removeCodeBlock(resp);
        BatchActionMemories batchActions = parseBatchActions(analyzedMsg);
        if (batchActions == null || CollectionUtils.isEmpty(batchActions.getActions())) {
            log.warn("Batch memory analysis returned empty actions, raw:{}", analyzedMsg);
            return;
        }

        semanticMemoryService.applyActions(batchActions, scope, request.resolveOwnerUserId(), candidates);
    }

    private void dispatchInstructions(MemoryAddParam request, MemoryScope scope, List<String> instructions, AbstractLLMService llmService) {
        MergeCandidates candidates = instructionMemoryService.searchMergeCandidates(instructions, scope);
        if (candidates.isEmpty()) {
            log.info("No non-blank instruction left to analyze");
            return;
        }

        String analyzePrompt = LongTermMemoryPrompt.buildBatchUpdatePrompt(candidates.factToOldMemoriesForPrompt);
        long analysisStart = System.currentTimeMillis();
        ChatResponse analyzeResp = llmService.chat(buildAnalysisRequest(request, analyzePrompt));
        recordLlmCall(request, analyzeResp, LLMCallRecordSourceType.LONG_TERM_MEMORY_ANALYSIS,
                System.currentTimeMillis() - analysisStart);

        String analyzedMsg = AdiStringUtil.removeCodeBlock(analyzeResp.aiMessage().text());
        BatchActionMemories batchActions = parseBatchActions(analyzedMsg);
        if (batchActions == null || CollectionUtils.isEmpty(batchActions.getActions())) {
            log.warn("Instruction analysis returned empty actions, raw:{}", analyzedMsg);
            return;
        }

        instructionMemoryService.applyActions(batchActions, scope,
                request.resolveOwnerUserId(), request.getSourceMsgId(), candidates);

        long aliveCount = scope.isCharacter()
                ? characterMemoryInstructionService.countAliveByCharacter(scope.getScopeId())
                : characterMemoryInstructionService.countAliveByScope(scope);
        if (aliveCount > CharacterMemoryInstructionService.INJECTION_LIMIT) {
            instructionMemoryCompressor.compressAsync(request);
        }
    }

    private SseAskParam buildExtractionRequest(MemoryAddParam request, String inputMessage) {
        SseAskParam sseAskParam = new SseAskParam();
        sseAskParam.setUuid(UuidUtil.createShort());
        sseAskParam.setHttpRequestParams(
                ChatModelRequest.builder()
                        .systemMessage(LongTermMemoryPrompt.FACT_RETRIEVAL_PROMPT)
                        .userMessage(inputMessage)
                        .responseFormat(RESPONSE_FORMAT_TYPE_JSON_OBJECT)
                        .build()
        );
        sseAskParam.setModelName(request.getModelName());
        sseAskParam.setUser(request.getUser());
        return sseAskParam;
    }

    private SseAskParam buildAnalysisRequest(MemoryAddParam request, String analyzePrompt) {
        return SseAskParam.builder()
                .uuid(UuidUtil.createShort())
                .httpRequestParams(
                        ChatModelRequest.builder()
                                .userMessage(analyzePrompt)
                                .responseFormat(RESPONSE_FORMAT_TYPE_JSON_OBJECT)
                                .build()
                )
                .modelName(request.getModelName())
                .user(request.getUser())
                .build();
    }

    private void recordLlmCall(MemoryAddParam request, ChatResponse response,
                               LLMCallRecordSourceType sourceType, long durationMs) {
        int[] tokens = extractTokenUsage(response);
        LLMCallRecord record = new LLMCallRecord();
        record.setUuid(UuidUtil.createShort());
        record.setSourceType(sourceType.getValue());
        record.setSourceId(request.getSourceMsgId() != null ? request.getSourceMsgId() : 0L);
        record.setUserId(request.resolveOwnerUserId());
        record.setModelPlatform(request.getModelPlatform());
        record.setModelName(request.getModelName());
        record.setInputTokens(tokens[0]);
        record.setOutputTokens(tokens[1]);
        record.setDuration(NumberUtil.saturatedCastToInt(durationMs));
        saveCallRecord(record);
        appendCostSafely(request.getUser(), tokens[0] + tokens[1], request.isFreeToken());
    }

    private ExtractedMemories emptyMemories() {
        return parseExtractedMemories(null);
    }

    private List<String> memorableFacts(List<String> facts) {
        List<String> memorable = new ArrayList<>();
        if (facts == null) {
            return memorable;
        }
        for (String fact : facts) {
            if (StringUtils.isNotBlank(fact)) {
                memorable.add(fact);
            }
        }
        return memorable;
    }

    private List<ExtractedEpisodicEvent> memorableEpisodes(List<ExtractedEpisodicEvent> events) {
        List<ExtractedEpisodicEvent> memorable = new ArrayList<>();
        if (events == null) {
            return memorable;
        }
        for (ExtractedEpisodicEvent event : events) {
            if (event != null && StringUtils.isNotBlank(event.getSummary())) {
                memorable.add(event);
            }
        }
        return memorable;
    }

    private String errorText(Throwable error) {
        String text = error.getMessage();
        if (StringUtils.isBlank(text)) {
            text = error.getClass().getSimpleName();
        }
        text = text.replace('\n', ' ');
        return text.length() <= 500 ? text : text.substring(0, 500);
    }

    private ExtractedMemories parseExtractedMemories(String raw) {
        ExtractedMemories empty = new ExtractedMemories();
        empty.setSemanticFacts(new ArrayList<>());
        empty.setEpisodicEvents(new ArrayList<>());
        empty.setInstructions(new ArrayList<>());
        if (StringUtils.isBlank(raw)) {
            return empty;
        }

        try {
            ExtractedMemories newFormat = JsonUtil.fromJson(raw, ExtractedMemories.class);
            if (newFormat != null
                    && (newFormat.getSemanticFacts() != null || newFormat.getEpisodicEvents() != null
                    || newFormat.getInstructions() != null)) {
                if (newFormat.getSemanticFacts() == null) {
                    newFormat.setSemanticFacts(new ArrayList<>());
                }
                if (newFormat.getEpisodicEvents() == null) {
                    newFormat.setEpisodicEvents(new ArrayList<>());
                }
                if (newFormat.getInstructions() == null) {
                    newFormat.setInstructions(new ArrayList<>());
                }
                return newFormat;
            }
        } catch (Exception e) {
            log.debug("New ExtractedMemories format parse failed, will try legacy. raw:{}", raw);
        }

        try {
            List<String> facts;
            if (raw.trim().startsWith("[")) {
                facts = JsonUtil.toList(raw, String.class);
            } else {
                ExtractedFact extractedFact = JsonUtil.fromJson(raw, ExtractedFact.class);
                facts = extractedFact != null ? extractedFact.getFacts() : null;
            }
            if (facts != null && !facts.isEmpty()) {
                empty.setSemanticFacts(new ArrayList<>(facts));
            } else {
                log.warn("Content cannot be parsed as facts/memories, raw content:{}", raw);
            }
        } catch (Exception e) {
            log.warn("Failed to parse extraction JSON, raw:{}, err:{}", raw, e.getMessage());
        }
        return empty;
    }

    private BatchActionMemories parseBatchActions(String json) {
        try {
            return JsonUtil.fromJson(json, BatchActionMemories.class);
        } catch (Exception e) {
            log.warn("Failed to parse BatchActionMemories, raw:{}, err:{}", json, e.getMessage());
            return null;
        }
    }

    private int[] extractTokenUsage(ChatResponse response) {
        if (response != null && response.metadata() != null && response.metadata().tokenUsage() != null) {
            return new int[]{
                    response.metadata().tokenUsage().inputTokenCount() != null
                            ? response.metadata().tokenUsage().inputTokenCount() : 0,
                    response.metadata().tokenUsage().outputTokenCount() != null
                            ? response.metadata().tokenUsage().outputTokenCount() : 0
            };
        }
        return new int[]{0, 0};
    }

    private void saveCallRecord(LLMCallRecord record) {
        if (record.getInputTokens() == 0 && record.getOutputTokens() == 0) {
            return;
        }
        try {
            llmCallRecordService.saveAsync(record);
        } catch (Exception e) {
            log.error("Failed to save LLM call record, sourceType: {}", record.getSourceType(), e);
        }
    }

    private void appendCostSafely(User user, int totalTokens, boolean isFreeToken) {
        if (user == null || totalTokens <= 0) {
            return;
        }
        try {
            userDayCostService.appendCostToUser(user, totalTokens, isFreeToken);
        } catch (Exception e) {
            log.error("Failed to append long-term memory cost for userId: {}", user.getId(), e);
        }
    }

    private String toInputMessage(String userMessage, String assistantMessage) {
        return """
                Input:
                user: %s
                assistant: %s
                """.formatted(userMessage, assistantMessage);
    }
}
