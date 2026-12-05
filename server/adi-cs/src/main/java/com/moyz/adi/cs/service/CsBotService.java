package com.moyz.adi.cs.service;

import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.moyz.adi.common.entity.AiModel;
import com.moyz.adi.common.entity.KnowledgeBase;
import com.moyz.adi.common.entity.Workflow;
import com.moyz.adi.common.enums.ErrorEnum;
import com.moyz.adi.common.exception.BaseException;
import com.moyz.adi.common.memory.vo.MemoryScope;
import com.moyz.adi.common.service.AiModelService;
import com.moyz.adi.common.service.CharacterMemoryInstructionService;
import com.moyz.adi.common.service.KnowledgeBaseService;
import com.moyz.adi.common.service.WorkflowService;
import com.moyz.adi.common.util.JsonUtil;
import com.moyz.adi.common.util.UuidUtil;
import com.moyz.adi.cs.dto.CsBotAdminResp;
import com.moyz.adi.cs.dto.CsBotPublicResp;
import com.moyz.adi.cs.dto.CsBotSaveReq;
import com.moyz.adi.cs.dto.CsGuardrailConfigDto;
import com.moyz.adi.cs.dto.CsHandoffPolicyDto;
import com.moyz.adi.cs.entity.CsBot;
import com.moyz.adi.cs.mapper.CsBotMapper;
import com.moyz.adi.cs.tool.CsToolRegistry;
import jakarta.annotation.Resource;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class CsBotService extends ServiceImpl<CsBotMapper, CsBot> {

    @Resource
    private AiModelService aiModelService;

    @Resource
    private KnowledgeBaseService knowledgeBaseService;

    @Resource
    private WorkflowService workflowService;

    @Resource
    private CharacterMemoryInstructionService characterMemoryInstructionService;

    @Resource
    private CsToolRegistry csToolRegistry;

    public CsBot getDefaultEnabledBot() {
        CsBot bot = this.lambdaQuery()
                .eq(CsBot::getIsDeleted, false)
                .eq(CsBot::getIsEnable, true)
                .orderByDesc(CsBot::getIsDefault)
                .orderByAsc(CsBot::getId)
                .last("limit 1")
                .one();
        if (bot == null) {
            throw new BaseException(ErrorEnum.A_DATA_NOT_FOUND.getCode(), "未配置可用的默认客服机器人");
        }
        return bot;
    }

    public CsBot resolveBotForSession(String botUuid) {
        if (StringUtils.isBlank(botUuid)) {
            return getDefaultEnabledBot();
        }
        CsBot bot = this.lambdaQuery()
                .eq(CsBot::getUuid, botUuid.trim())
                .eq(CsBot::getIsDeleted, false)
                .eq(CsBot::getIsEnable, true)
                .one();
        if (bot == null) {
            throw new BaseException(ErrorEnum.A_DATA_NOT_FOUND.getCode(), "指定的客服机器人不存在或已禁用: " + botUuid);
        }
        return bot;
    }

    public CsBot findByUuid(String uuid) {
        if (StringUtils.isBlank(uuid)) {
            return null;
        }
        return this.lambdaQuery()
                .eq(CsBot::getUuid, uuid.trim())
                .eq(CsBot::getIsDeleted, false)
                .one();
    }

    public CsBot requireByUuid(String uuid) {
        CsBot bot = findByUuid(uuid);
        if (bot == null) {
            throw new BaseException(ErrorEnum.A_DATA_NOT_FOUND.getCode(), "客服机器人不存在: " + uuid);
        }
        return bot;
    }

    public List<CsBotAdminResp> listAllAdminBots() {
        List<CsBot> bots = this.lambdaQuery()
                .eq(CsBot::getIsDeleted, false)
                .orderByDesc(CsBot::getIsDefault)
                .orderByDesc(CsBot::getIsEnable)
                .orderByAsc(CsBot::getId)
                .list();
        if (bots.isEmpty()) {
            return Collections.emptyList();
        }
        Map<Long, AiModel> modelMap = loadModelsByIds(bots);
        Map<String, Workflow> workflowMap = loadWorkflowsByUuids(bots);
        return bots.stream()
                .map(bot -> toAdminResp(bot, modelMap, workflowMap))
                .toList();
    }

    public CsBotAdminResp getAdminBotByUuid(String uuid) {
        CsBot bot = requireByUuid(uuid);
        Map<Long, AiModel> modelMap = loadModelsByIds(List.of(bot));
        Map<String, Workflow> workflowMap = loadWorkflowsByUuids(List.of(bot));
        return toAdminResp(bot, modelMap, workflowMap);
    }

    @Transactional(rollbackFor = Exception.class)
    public CsBotAdminResp saveOrUpdateBot(CsBotSaveReq req) {
        if (req == null || StringUtils.isBlank(req.getName())) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "机器人名称不能为空");
        }
        boolean isUpdate = StringUtils.isNotBlank(req.getUuid());
        CsBot existing = isUpdate ? requireByUuid(req.getUuid()) : null;

        Long chatModelId = normalizeModelId(req.getChatModelId(), "主力对话模型");
        Long fastModelId = normalizeModelId(req.getFastModelId(), "轻量路由模型");

        List<String> normalizedKbUuids = normalizeStringList(req.getKbUuids());
        String kbIdsCsv = resolveKbIdsCsv(normalizedKbUuids);

        List<String> normalizedToolCodes = normalizeAndValidateToolCodes(req.getToolCodes());
        String afterSaleWorkflowUuid = normalizeAndValidateWorkflowUuid(req.getAfterSaleWorkflowUuid());

        boolean enableFlag = req.getIsEnable() != null
                ? req.getIsEnable()
                : (existing != null ? Boolean.TRUE.equals(existing.getIsEnable()) : true);
        boolean defaultFlag = req.getIsDefault() != null
                ? req.getIsDefault()
                : (existing != null && Boolean.TRUE.equals(existing.getIsDefault()));

        if (defaultFlag && !enableFlag) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "默认客服机器人必须处于启用状态");
        }

        CsBot entity = existing != null ? existing : new CsBot();
        if (!isUpdate) {
            entity.setUuid(UuidUtil.createShort());
        }
        entity.setName(req.getName().trim());
        entity.setAvatar(StringUtils.defaultString(req.getAvatar()).trim());
        entity.setWelcomeMessage(StringUtils.defaultString(req.getWelcomeMessage()));
        entity.setQuickQuestions(toJsonStringArray(normalizeStringList(req.getQuickQuestions())));
        entity.setSystemPrompt(StringUtils.defaultString(req.getSystemPrompt()));
        entity.setChatModelId(chatModelId);
        entity.setFastModelId(fastModelId);
        entity.setKbIds(kbIdsCsv);
        entity.setKbUuids(toJsonStringArray(normalizedKbUuids));
        entity.setToolCodes(toJsonStringArray(normalizedToolCodes));
        entity.setAfterSaleWorkflowUuid(afterSaleWorkflowUuid);
        entity.setHandoffPolicy(mergeHandoffPolicyJson(existing != null ? existing.getHandoffPolicy() : null, req.getHandoffPolicy()));
        entity.setGuardrailConfig(mergeGuardrailConfigJson(existing != null ? existing.getGuardrailConfig() : null, req.getGuardrailConfig()));
        entity.setIsEnable(enableFlag);
        entity.setIsDefault(defaultFlag);

        if (defaultFlag) {
            clearOtherDefaultBots(isUpdate ? entity.getUuid() : null);
        }

        if (isUpdate) {
            this.updateById(entity);
        } else {
            this.save(entity);
        }

        return getAdminBotByUuid(entity.getUuid());
    }

    @Transactional(rollbackFor = Exception.class)
    public CsBotAdminResp setBotEnabled(String uuid, boolean enable) {
        CsBot bot = requireByUuid(uuid);
        if (!enable && Boolean.TRUE.equals(bot.getIsDefault())) {
            long otherEnabledCount = this.lambdaQuery()
                    .eq(CsBot::getIsDeleted, false)
                    .eq(CsBot::getIsEnable, true)
                    .ne(CsBot::getId, bot.getId())
                    .count();
            if (otherEnabledCount == 0) {
                throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "系统至少需保留一个启用中的默认客服机器人");
            }
        }
        this.lambdaUpdate()
                .eq(CsBot::getId, bot.getId())
                .set(CsBot::getIsEnable, enable)
                .set(!enable, CsBot::getIsDefault, false)
                .update();
        return getAdminBotByUuid(uuid);
    }

    @Transactional(rollbackFor = Exception.class)
    public CsBotAdminResp setDefaultBot(String uuid) {
        CsBot bot = requireByUuid(uuid);
        if (!Boolean.TRUE.equals(bot.getIsEnable())) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "请先启用该机器人再设为默认");
        }
        clearOtherDefaultBots(bot.getUuid());
        this.lambdaUpdate()
                .eq(CsBot::getId, bot.getId())
                .set(CsBot::getIsDefault, true)
                .update();
        return getAdminBotByUuid(uuid);
    }

    @Transactional(rollbackFor = Exception.class)
    public boolean softDeleteBot(String uuid) {
        CsBot bot = requireByUuid(uuid);
        if (Boolean.TRUE.equals(bot.getIsDefault())) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "默认客服机器人不可直接删除，请先切换其他默认机器人");
        }
        long aliveCount = this.lambdaQuery()
                .eq(CsBot::getIsDeleted, false)
                .count();
        if (aliveCount <= 1) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "系统至少需保留一个客服机器人");
        }
        return this.lambdaUpdate()
                .eq(CsBot::getId, bot.getId())
                .set(CsBot::getIsDeleted, true)
                .set(CsBot::getIsEnable, false)
                .set(CsBot::getIsDefault, false)
                .update();
    }

    public CsBotPublicResp toPublicResp(CsBot bot) {
        CsBotPublicResp resp = new CsBotPublicResp();
        resp.setUuid(bot.getUuid());
        resp.setName(bot.getName());
        resp.setAvatar(bot.getAvatar());
        resp.setWelcomeMessage(bot.getWelcomeMessage());
        resp.setQuickQuestions(parseStringArray(bot.getQuickQuestions()));
        return resp;
    }

    public CsBotAdminResp toAdminResp(CsBot bot, Map<Long, AiModel> modelMap, Map<String, Workflow> workflowMap) {
        CsBotAdminResp resp = new CsBotAdminResp();
        resp.setUuid(bot.getUuid());
        resp.setName(bot.getName());
        resp.setAvatar(StringUtils.defaultString(bot.getAvatar()));
        resp.setWelcomeMessage(StringUtils.defaultString(bot.getWelcomeMessage()));
        resp.setQuickQuestions(parseStringArray(bot.getQuickQuestions()));
        resp.setSystemPrompt(StringUtils.defaultString(bot.getSystemPrompt()));

        long chatModelId = bot.getChatModelId() != null ? bot.getChatModelId() : 0L;
        resp.setChatModelId(chatModelId);
        AiModel chatModel = chatModelId > 0 ? modelMap.get(chatModelId) : null;
        if (chatModel != null) {
            resp.setChatModelName(chatModel.getName());
            resp.setChatModelTitle(StringUtils.defaultIfBlank(chatModel.getTitle(), chatModel.getName()));
        }

        long fastModelId = bot.getFastModelId() != null ? bot.getFastModelId() : 0L;
        resp.setFastModelId(fastModelId);
        AiModel fastModel = fastModelId > 0 ? modelMap.get(fastModelId) : null;
        if (fastModel != null) {
            resp.setFastModelName(fastModel.getName());
            resp.setFastModelTitle(StringUtils.defaultIfBlank(fastModel.getTitle(), fastModel.getName()));
        }

        resp.setKbUuids(parseStringArray(bot.getKbUuids()));
        resp.setToolCodes(parseStringArray(bot.getToolCodes()));

        String wfUuid = StringUtils.defaultString(bot.getAfterSaleWorkflowUuid());
        resp.setAfterSaleWorkflowUuid(wfUuid);
        if (StringUtils.isNotBlank(wfUuid) && workflowMap.containsKey(wfUuid)) {
            resp.setAfterSaleWorkflowTitle(workflowMap.get(wfUuid).getTitle());
        }

        resp.setHandoffPolicy(parseHandoffPolicy(bot.getHandoffPolicy()));
        resp.setGuardrailConfig(parseGuardrailConfig(bot.getGuardrailConfig()));
        resp.setIsDefault(Boolean.TRUE.equals(bot.getIsDefault()));
        resp.setIsEnable(Boolean.TRUE.equals(bot.getIsEnable()));
        long instructionCount = (characterMemoryInstructionService != null && bot.getId() != null)
                ? characterMemoryInstructionService.countAliveByScope(MemoryScope.ofBot(bot.getId()))
                : 0L;
        resp.setInstructionCount(instructionCount);
        resp.setCreateTime(bot.getCreateTime());
        resp.setUpdateTime(bot.getUpdateTime());
        return resp;
    }

    void clearOtherDefaultBots(String excludeUuid) {
        this.lambdaUpdate()
                .eq(CsBot::getIsDeleted, false)
                .eq(CsBot::getIsDefault, true)
                .ne(StringUtils.isNotBlank(excludeUuid), CsBot::getUuid, excludeUuid)
                .set(CsBot::getIsDefault, false)
                .update();
    }

    private Long normalizeModelId(Long modelId, String label) {
        if (modelId == null || modelId <= 0) {
            return 0L;
        }
        if (aiModelService != null) {
            AiModel model = aiModelService.getById(modelId);
            if (model == null || Boolean.TRUE.equals(model.getIsDeleted())) {
                throw new BaseException(ErrorEnum.A_MODEL_NOT_FOUND.getCode(), label + "不存在: " + modelId);
            }
        }
        return modelId;
    }

    private String resolveKbIdsCsv(List<String> kbUuids) {
        if (kbUuids.isEmpty() || knowledgeBaseService == null) {
            return "";
        }
        List<KnowledgeBase> kbs = knowledgeBaseService.lambdaQuery()
                .in(KnowledgeBase::getUuid, kbUuids)
                .eq(KnowledgeBase::getIsDeleted, false)
                .list();
        Map<String, Long> uuidToId = kbs.stream()
                .collect(Collectors.toMap(KnowledgeBase::getUuid, KnowledgeBase::getId, (a, b) -> a));
        List<String> resolvedIds = new ArrayList<>();
        for (String uuid : kbUuids) {
            Long kbId = uuidToId.get(uuid);
            if (kbId == null) {
                throw new BaseException(ErrorEnum.A_DATA_NOT_FOUND.getCode(), "绑定的知识库不存在: " + uuid);
            }
            resolvedIds.add(String.valueOf(kbId));
        }
        return String.join(",", resolvedIds);
    }

    private List<String> normalizeAndValidateToolCodes(List<String> toolCodes) {
        List<String> normalized = normalizeStringList(toolCodes);
        if (csToolRegistry != null) {
            for (String code : normalized) {
                if (csToolRegistry.get(code) == null) {
                    throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "未知的电商工具编码: " + code);
                }
            }
        }
        return normalized;
    }

    private String normalizeAndValidateWorkflowUuid(String wfUuid) {
        if (StringUtils.isBlank(wfUuid)) {
            return "";
        }
        String trimmed = wfUuid.trim();
        if (workflowService != null) {
            Workflow wf = workflowService.getByUuid(trimmed);
            if (wf == null) {
                throw new BaseException(ErrorEnum.A_WF_NOT_FOUND.getCode(), "绑定的售后工作流不存在: " + trimmed);
            }
        }
        return trimmed;
    }

    private Map<Long, AiModel> loadModelsByIds(List<CsBot> bots) {
        if (aiModelService == null) {
            return Collections.emptyMap();
        }
        Set<Long> ids = new LinkedHashSet<>();
        for (CsBot bot : bots) {
            if (bot.getChatModelId() != null && bot.getChatModelId() > 0) {
                ids.add(bot.getChatModelId());
            }
            if (bot.getFastModelId() != null && bot.getFastModelId() > 0) {
                ids.add(bot.getFastModelId());
            }
        }
        if (ids.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, AiModel> map = new HashMap<>();
        for (AiModel model : aiModelService.listByIds(ids)) {
            if (model != null && !Boolean.TRUE.equals(model.getIsDeleted())) {
                map.put(model.getId(), model);
            }
        }
        return map;
    }

    private Map<String, Workflow> loadWorkflowsByUuids(List<CsBot> bots) {
        if (workflowService == null) {
            return Collections.emptyMap();
        }
        Set<String> uuids = bots.stream()
                .map(CsBot::getAfterSaleWorkflowUuid)
                .filter(StringUtils::isNotBlank)
                .map(String::trim)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (uuids.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, Workflow> map = new HashMap<>();
        List<Workflow> list = workflowService.lambdaQuery()
                .in(Workflow::getUuid, uuids)
                .eq(Workflow::getIsDeleted, false)
                .list();
        for (Workflow wf : list) {
            map.put(wf.getUuid(), wf);
        }
        return map;
    }

    private CsHandoffPolicyDto parseHandoffPolicy(JsonNode node) {
        CsHandoffPolicyDto dto = new CsHandoffPolicyDto();
        if (node == null || !node.isObject()) {
            return dto;
        }
        if (node.has("low_score_threshold") && node.get("low_score_threshold").isNumber()) {
            dto.setLowScoreThreshold(node.get("low_score_threshold").asDouble());
        }
        if (node.has("faq_fast_threshold") && node.get("faq_fast_threshold").isNumber()) {
            dto.setFaqFastThreshold(node.get("faq_fast_threshold").asDouble());
        }
        if (node.has("max_consecutive_dislikes") && node.get("max_consecutive_dislikes").isInt()) {
            dto.setMaxConsecutiveDislikes(node.get("max_consecutive_dislikes").asInt());
        }
        if (node.has("enable_sentiment_handoff") && node.get("enable_sentiment_handoff").isBoolean()) {
            dto.setEnableSentimentHandoff(node.get("enable_sentiment_handoff").asBoolean());
        }
        if (node.has("high_value_refund_threshold") && node.get("high_value_refund_threshold").isNumber()) {
            dto.setHighValueRefundThreshold(node.get("high_value_refund_threshold").decimalValue());
        }
        if (node.has("explicit_keywords")) {
            dto.setExplicitKeywords(parseStringArray(node.get("explicit_keywords")));
        }
        return dto;
    }

    private ObjectNode mergeHandoffPolicyJson(JsonNode existing, CsHandoffPolicyDto dto) {
        ObjectNode out = existing != null && existing.isObject()
                ? ((ObjectNode) existing.deepCopy())
                : JsonUtil.getObjectMapper().createObjectNode();
        CsHandoffPolicyDto effective = dto != null ? dto : parseHandoffPolicy(existing);
        out.put("low_score_threshold", effective.getLowScoreThreshold() != null ? effective.getLowScoreThreshold() : 0.55);
        out.put("faq_fast_threshold", effective.getFaqFastThreshold() != null ? effective.getFaqFastThreshold() : 0.88);
        out.put("max_consecutive_dislikes", effective.getMaxConsecutiveDislikes() != null ? effective.getMaxConsecutiveDislikes() : 2);
        out.put("enable_sentiment_handoff", effective.getEnableSentimentHandoff() == null || effective.getEnableSentimentHandoff());
        BigDecimal threshold = effective.getHighValueRefundThreshold() != null
                ? effective.getHighValueRefundThreshold()
                : new BigDecimal("500");
        out.put("high_value_refund_threshold", threshold);
        out.set("explicit_keywords", toJsonStringArray(normalizeStringList(effective.getExplicitKeywords())));
        return out;
    }

    private CsGuardrailConfigDto parseGuardrailConfig(JsonNode node) {
        CsGuardrailConfigDto dto = new CsGuardrailConfigDto();
        if (node == null || !node.isObject()) {
            return dto;
        }
        if (node.has("enable_sensitive_filter") && node.get("enable_sensitive_filter").isBoolean()) {
            dto.setEnableSensitiveFilter(node.get("enable_sensitive_filter").asBoolean());
        }
        if (node.has("strict_policy_grounding") && node.get("strict_policy_grounding").isBoolean()) {
            dto.setStrictPolicyGrounding(node.get("strict_policy_grounding").asBoolean());
        }
        if (node.has("sensitive_words")) {
            dto.setSensitiveWords(parseStringArray(node.get("sensitive_words")));
        }
        if (node.has("forbidden_promises")) {
            dto.setForbiddenPromises(parseStringArray(node.get("forbidden_promises")));
        }
        return dto;
    }

    private ObjectNode mergeGuardrailConfigJson(JsonNode existing, CsGuardrailConfigDto dto) {
        ObjectNode out = existing != null && existing.isObject()
                ? ((ObjectNode) existing.deepCopy())
                : JsonUtil.getObjectMapper().createObjectNode();
        CsGuardrailConfigDto effective = dto != null ? dto : parseGuardrailConfig(existing);
        out.put("enable_sensitive_filter", effective.getEnableSensitiveFilter() == null || effective.getEnableSensitiveFilter());
        out.put("strict_policy_grounding", effective.getStrictPolicyGrounding() == null || effective.getStrictPolicyGrounding());
        out.set("sensitive_words", toJsonStringArray(normalizeStringList(effective.getSensitiveWords())));
        out.set("forbidden_promises", toJsonStringArray(normalizeStringList(effective.getForbiddenPromises())));
        return out;
    }

    private List<String> normalizeStringList(List<String> items) {
        if (items == null || items.isEmpty()) {
            return new ArrayList<>();
        }
        Set<String> dedup = new LinkedHashSet<>();
        for (String item : items) {
            if (StringUtils.isNotBlank(item)) {
                dedup.add(item.trim());
            }
        }
        return new ArrayList<>(dedup);
    }

    private ArrayNode toJsonStringArray(List<String> items) {
        ArrayNode arr = JsonUtil.getObjectMapper().createArrayNode();
        for (String item : items) {
            arr.add(item);
        }
        return arr;
    }

    private List<String> parseStringArray(JsonNode node) {
        List<String> list = new ArrayList<>();
        if (node != null && node.isArray()) {
            for (JsonNode item : node) {
                if (item != null && !item.isNull()) {
                    String text = item.asText();
                    if (StringUtils.isNotBlank(text)) {
                        list.add(text);
                    }
                }
            }
        }
        return list;
    }
}
