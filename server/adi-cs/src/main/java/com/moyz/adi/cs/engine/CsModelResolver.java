package com.moyz.adi.cs.engine;

import com.moyz.adi.common.cosntant.AdiConstant;
import com.moyz.adi.common.entity.AiModel;
import com.moyz.adi.common.entity.LLMCallRecord;
import com.moyz.adi.common.enums.LLMCallRecordSourceType;
import com.moyz.adi.common.helper.LLMContext;
import com.moyz.adi.common.languagemodel.AbstractLLMService;
import com.moyz.adi.common.service.LLMCallRecordService;
import com.moyz.adi.common.util.UuidUtil;
import com.moyz.adi.common.vo.ChatModelBuilderProperties;
import com.moyz.adi.cs.entity.CsBot;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.output.TokenUsage;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 客服场景分层模型解析器：
 * <ul>
 *   <li>轻量分类/摘要模型：优先 {@code cs_bot.fast_model_id}，回退至 {@code chat_model_id} 与全局默认模型；</li>
 *   <li>主力对话模型：优先 {@code cs_bot.chat_model_id}，回退至全局默认模型；</li>
 *   <li>视觉多模态模型：复用现有 {@code type=vision} 或支持 {@code image} 输入的已启用模型。</li>
 * </ul>
 * 若当前环境未配置/未启用在线 LLM（如离线测试或未填 API Key），安全返回 {@link Optional#empty()}，不阻塞确定性规则/工具链路。
 */
@Slf4j
@Component
public class CsModelResolver {

    @Resource
    private LLMCallRecordService llmCallRecordService;

    public Optional<AbstractLLMService> resolveFastModel(CsBot bot) {
        if (bot != null && bot.getFastModelId() != null && bot.getFastModelId() > 0) {
            Optional<AbstractLLMService> fast = findEnabledById(bot.getFastModelId());
            if (fast.isPresent()) {
                return fast;
            }
        }
        return resolveChatModel(bot);
    }

    public Optional<AbstractLLMService> resolveChatModel(CsBot bot) {
        if (bot != null && bot.getChatModelId() != null && bot.getChatModelId() > 0) {
            Optional<AbstractLLMService> main = findEnabledById(bot.getChatModelId());
            if (main.isPresent()) {
                return main;
            }
        }
        try {
            return LLMContext.getFirstEnableAndFree()
                    .filter(AbstractLLMService::isEnabled);
        } catch (Exception e) {
            log.debug("No default enabled LLM service available: {}", e.getMessage());
            return Optional.empty();
        }
    }

    public Optional<AbstractLLMService> resolveVisionModel() {
        try {
            for (AbstractLLMService service : LLMContext.getAllServices()) {
                if (service == null || service.getAiModel() == null || !service.isEnabled()) {
                    continue;
                }
                AiModel model = service.getAiModel();
                if (!Boolean.TRUE.equals(model.getIsEnable())) {
                    continue;
                }
                if (AdiConstant.ModelType.VISION.equalsIgnoreCase(model.getType())
                        || StringUtils.containsIgnoreCase(model.getInputTypes(), AdiConstant.LLM_INPUT_TYPE_IMAGE)) {
                    return Optional.of(service);
                }
            }
        } catch (Exception e) {
            log.debug("Failed to scan vision model services: {}", e.getMessage());
        }
        return Optional.empty();
    }

    protected Optional<AbstractLLMService> findEnabledById(Long modelId) {
        try {
            AbstractLLMService svc = LLMContext.getServiceById(modelId, false);
            if (svc != null && svc.isEnabled()) {
                return Optional.of(svc);
            }
        } catch (Exception e) {
            log.debug("Model id={} unavailable: {}", modelId, e.getMessage());
        }
        return Optional.empty();
    }

    /**
     * 基于业务事实上下文与长期记忆调用主力模型生成润色答复；若无可用 LLM 或调用失败，安全回退至确定性兜底文本。
     */
    public String generateGroundedReply(CsBot bot,
                                        String memoryPromptBlock,
                                        String userQuery,
                                        String factualContext,
                                        double temperature,
                                        String fallbackReply) {
        Optional<AbstractLLMService> modelOpt = resolveChatModel(bot);
        if (modelOpt.isEmpty()) {
            return fallbackReply;
        }
        try {
            ChatModel chatModel = modelOpt.get().buildChatLLM(
                    ChatModelBuilderProperties.builder().temperature(temperature).build());
            StringBuilder sys = new StringBuilder();
            if (bot != null && StringUtils.isNotBlank(bot.getSystemPrompt())) {
                sys.append(bot.getSystemPrompt().trim()).append("\n\n");
            } else {
                sys.append("你是专业、简洁、礼貌的电商智能客服，请严格依据给定的真实商品/订单/物流/政策事实回复买家，严禁编造信息或私自承诺超范围赔付。\n\n");
            }
            if (StringUtils.isNotBlank(memoryPromptBlock)) {
                sys.append(memoryPromptBlock).append("\n\n");
            }
            sys.append("请直接输出给买家的简洁中文回复（不超过220字），不要输出JSON或系统内部字段。");

            StringBuilder user = new StringBuilder();
            user.append("【买家提问】\n").append(userQuery).append("\n\n");
            user.append("【已核查的真实业务与知识库依据】\n").append(factualContext);

            List<ChatMessage> messages = new ArrayList<>();
            messages.add(SystemMessage.from(sys.toString()));
            messages.add(UserMessage.from(user.toString()));

            long callStart = System.currentTimeMillis();
            ChatResponse response = chatModel.chat(messages);
            recordLlmCallSafely(modelOpt.get(), response, System.currentTimeMillis() - callStart);
            if (response != null && response.aiMessage() != null && StringUtils.isNotBlank(response.aiMessage().text())) {
                return response.aiMessage().text().trim();
            }
        } catch (Exception e) {
            log.warn("Main LLM grounded generation failed, using deterministic fallback: {}", e.getMessage());
        }
        return fallbackReply;
    }

    private void recordLlmCallSafely(AbstractLLMService llmService, ChatResponse response, long durationMs) {
        if (llmCallRecordService == null || response == null || llmService == null || llmService.getAiModel() == null) {
            return;
        }
        try {
            TokenUsage usage = response.tokenUsage();
            LLMCallRecord record = new LLMCallRecord();
            record.setUuid(UuidUtil.createShort());
            record.setSourceType(LLMCallRecordSourceType.CS_CHAT.getValue());
            record.setSourceId(0L);
            record.setUserId(0L);
            record.setModelPlatform(StringUtils.defaultString(llmService.getAiModel().getPlatform()));
            record.setModelName(StringUtils.defaultString(llmService.getAiModel().getName()));
            record.setInputTokens(usage != null && usage.inputTokenCount() != null ? usage.inputTokenCount() : 0);
            record.setOutputTokens(usage != null && usage.outputTokenCount() != null ? usage.outputTokenCount() : 0);
            record.setDuration((int) Math.max(1L, durationMs));
            record.setRequestTime(LocalDateTime.now());
            llmCallRecordService.saveAsync(record);
        } catch (Exception e) {
            log.debug("Skipped async LLMCallRecord persistence for CS chat: {}", e.getMessage());
        }
    }
}
