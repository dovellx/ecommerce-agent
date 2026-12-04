package com.moyz.adi.common.memory.longterm;

import com.moyz.adi.common.cosntant.AdiConstant;
import com.moyz.adi.common.entity.CharacterMemoryInstruction;
import com.moyz.adi.common.enums.MemoryScopeType;
import com.moyz.adi.common.memory.vo.BatchActionMemories;
import com.moyz.adi.common.memory.vo.InstructionCompressionDirectives;
import com.moyz.adi.common.memory.vo.MemoryScope;
import com.moyz.adi.common.service.CharacterMemoryInstructionService;
import com.moyz.adi.common.util.UuidUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 指令记忆服务：支持按 {@link MemoryScope} 解耦（兼容旧 CHARACTER 与电商客服 BOT 口径指令）。
 */
@Slf4j
@Service
public class InstructionMemoryService {

    @Resource
    private CharacterMemoryInstructionService characterMemoryInstructionService;

    public MergeCandidates searchMergeCandidates(List<String> rules, Long characterId) {
        return searchMergeCandidates(rules, MemoryScope.ofCharacter(characterId));
    }

    public MergeCandidates searchMergeCandidates(List<String> rules, MemoryScope scope) {
        Map<String, List<Map<String, String>>> ruleToOldMemoriesForPrompt = new LinkedHashMap<>();
        Map<String, Map<String, String>> ruleToTmpIdToUuid = new HashMap<>();

        List<CharacterMemoryInstruction> aliveRules = scope.isCharacter()
                ? characterMemoryInstructionService.listAllAliveByCharacter(scope.getScopeId())
                : characterMemoryInstructionService.listAllAliveByScope(scope);
        List<Map<String, String>> oldMemories = new ArrayList<>();
        Map<String, String> tmpIdToUuid = new HashMap<>();
        int i = 0;
        for (CharacterMemoryInstruction rule : aliveRules) {
            String tmpId = String.valueOf(i);
            oldMemories.add(Map.of("id", tmpId, "text", rule.getContent()));
            tmpIdToUuid.put(tmpId, rule.getUuid());
            i++;
        }

        for (String rule : rules) {
            if (StringUtils.isBlank(rule)) {
                continue;
            }
            ruleToOldMemoriesForPrompt.put(rule, oldMemories);
            ruleToTmpIdToUuid.put(rule, tmpIdToUuid);
        }
        return new MergeCandidates(ruleToOldMemoriesForPrompt, ruleToTmpIdToUuid);
    }

    public void applyActions(BatchActionMemories batchActions, Long characterId, Long userId,
                             Long sourceMsgId, MergeCandidates candidates) {
        applyActions(batchActions, MemoryScope.ofCharacter(characterId), userId, sourceMsgId, candidates);
    }

    public void applyActions(BatchActionMemories batchActions, MemoryScope scope, Long userId,
                             Long sourceMsgId, MergeCandidates candidates) {
        if (batchActions == null || batchActions.getActions() == null) {
            return;
        }
        for (BatchActionMemories.BatchActionMemory action : batchActions.getActions()) {
            try {
                applyAction(action, scope, userId, sourceMsgId, candidates);
            } catch (Exception ex) {
                log.warn("Apply instruction action failed, scope={}, action={}, error={}", scope, action, ex.getMessage());
            }
        }
    }

    /**
     * 直接新增一条按作用域隔离的指令规则（例如运营配置/沉淀的客服口径指令 MemoryScope.ofBot(botId)）。
     */
    public CharacterMemoryInstruction addInstructionRule(MemoryScope scope, Long userId, Long sourceMsgId, String text) {
        if (scope == null || StringUtils.isBlank(text)) {
            return null;
        }
        return addRule(scope, userId != null ? userId : -1L, sourceMsgId, text.trim());
    }

    private void applyAction(BatchActionMemories.BatchActionMemory action,
                             MemoryScope scope,
                             Long userId,
                             Long sourceMsgId,
                             MergeCandidates candidates) {
        if (action == null || StringUtils.isBlank(action.getEvent())) {
            return;
        }
        String event = action.getEvent().trim().toUpperCase();
        if (AdiConstant.MemoryEvent.NONE.equalsIgnoreCase(event)) {
            log.info("No changes required for instruction id: {}", action.getId());
            return;
        }

        if (AdiConstant.MemoryEvent.ADD.equalsIgnoreCase(event)) {
            if (StringUtils.isBlank(action.getText())) {
                log.warn("ADD instruction action missing text, skip");
                return;
            }
            addRule(scope, userId, sourceMsgId, action.getText());
            return;
        }

        Map<String, String> tmpIdToUuid = candidates.factToTmpIdToEmbeddingId.get(action.getFact());
        if (tmpIdToUuid == null) {
            log.warn("LLM hallucinated fact field, no matching context, fact={}, skip", action.getFact());
            return;
        }
        String tmpId = action.getId();
        if (StringUtils.isBlank(tmpId)) {
            log.warn("UPDATE/DELETE instruction action missing id, action={}, skip", action);
            return;
        }
        String uuid = tmpIdToUuid.get(tmpId);
        if (uuid == null) {
            log.warn("LLM hallucinated id, tmpId={} not in mapping, fact={}, skip", tmpId, action.getFact());
            return;
        }

        if (AdiConstant.MemoryEvent.DELETE.equalsIgnoreCase(event)) {
            characterMemoryInstructionService.softDeleteByUuid(uuid);
            return;
        }

        if (AdiConstant.MemoryEvent.UPDATE.equalsIgnoreCase(event)) {
            if (StringUtils.isBlank(action.getText())) {
                log.warn("UPDATE instruction action missing text, action={}, skip", action);
                return;
            }
            if (scope.isCharacter()) {
                characterMemoryInstructionService.upsertContent(uuid, scope.getScopeId(), action.getText(), userId);
            } else {
                characterMemoryInstructionService.upsertContent(uuid, scope, action.getText(), userId);
            }
            return;
        }

        log.warn("Unknown instruction event: {}, action={}", event, action);
    }

    private CharacterMemoryInstruction addRule(MemoryScope scope, Long userId, Long sourceMsgId, String text) {
        CharacterMemoryInstruction row = new CharacterMemoryInstruction();
        row.setUuid(UuidUtil.createShort());
        row.setCharacterId(scope.legacyCharacterId());
        row.setScopeType(scope.getScopeType().getValue());
        row.setScopeId(scope.getScopeId());
        row.setContent(text);
        row.setSourceMsgId(sourceMsgId != null ? sourceMsgId : -1L);
        row.setUserId(userId != null ? userId : -1L);
        characterMemoryInstructionService.save(row);
        return row;
    }

    public void applyCompressionDirectives(InstructionCompressionDirectives directives,
                                           List<CharacterMemoryInstruction> aliveRules) {
        Map<String, CharacterMemoryInstruction> byUuid = aliveRules.stream()
                .collect(Collectors.toMap(CharacterMemoryInstruction::getUuid, Function.identity(), (a, b) -> a));
        if (directives == null) {
            return;
        }
        if (CollectionUtils.isNotEmpty(directives.getDeletes())) {
            for (String uuid : directives.getDeletes()) {
                if (byUuid.containsKey(uuid)) {
                    characterMemoryInstructionService.softDeleteByUuid(uuid);
                }
            }
        }
        if (CollectionUtils.isNotEmpty(directives.getMerges())) {
            for (InstructionCompressionDirectives.Merge merge : directives.getMerges()) {
                CharacterMemoryInstruction keepRow = merge.getKeep() == null ? null : byUuid.get(merge.getKeep());
                if (keepRow == null || StringUtils.isBlank(merge.getText())) {
                    continue;
                }
                MemoryScopeType scopeType = MemoryScopeType.fromValue(keepRow.getScopeType());
                if (scopeType == MemoryScopeType.CHARACTER || keepRow.getScopeId() == null || keepRow.getScopeId() <= 0) {
                    characterMemoryInstructionService.upsertContent(merge.getKeep(),
                            keepRow.getCharacterId(), merge.getText(), keepRow.getUserId());
                } else {
                    characterMemoryInstructionService.upsertContent(merge.getKeep(),
                            MemoryScope.of(scopeType, keepRow.getScopeId()), merge.getText(), keepRow.getUserId());
                }
                if (CollectionUtils.isNotEmpty(merge.getDrop())) {
                    for (String uuid : merge.getDrop()) {
                        if (byUuid.containsKey(uuid) && !uuid.equals(merge.getKeep())) {
                            characterMemoryInstructionService.softDeleteByUuid(uuid);
                        }
                    }
                }
            }
        }
    }
}
