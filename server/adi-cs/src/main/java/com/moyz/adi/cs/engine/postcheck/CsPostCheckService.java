package com.moyz.adi.cs.engine.postcheck;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.moyz.adi.cs.engine.CsSessionContext;
import com.moyz.adi.cs.engine.guardrail.CsGuardrailService;
import com.moyz.adi.cs.entity.CsBot;
import com.moyz.adi.cs.entity.CsMessage;
import com.moyz.adi.cs.enums.CsMessageFeedbackEnum;
import com.moyz.adi.cs.enums.CsSenderTypeEnum;
import com.moyz.adi.cs.mapper.CsMessageMapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;

/**
 * L4 置信度与安全后置校验：
 * <ol>
 *   <li>违禁赔付承诺脱敏（依据 {@code cs_bot.guardrail_config.forbidden_promises}）；</li>
 *   <li>低置信度判定（{@code confidenceScore < handoff_policy.low_score_threshold}，默认 0.55）；</li>
 *   <li>连续点踩探测（读取 {@code cs_message} 最近 AI 回复，连续 {@code DISLIKE >= max_consecutive_dislikes}，默认 2）；</li>
 *   <li>高风险业务规则信号透传（大额退款 >500 元、超 7 天争议、物流异常滞留等）并返回引导转人工信号。</li>
 * </ol>
 */
@Slf4j
@Service
public class CsPostCheckService {

    public static final double DEFAULT_LOW_SCORE_THRESHOLD = 0.55D;
    public static final int DEFAULT_MAX_CONSECUTIVE_DISLIKES = 2;

    @Resource
    private CsMessageMapper csMessageMapper;

    @Resource
    private CsGuardrailService csGuardrailService;

    public PostCheckResult evaluate(CsSessionContext ctx,
                                    String rawReply,
                                    double confidenceScore,
                                    boolean pipelineSuggestHandoff,
                                    boolean pipelineSuggestTicket,
                                    String pipelineHandoffReason) {
        CsBot bot = ctx != null ? ctx.getBot() : null;
        String sanitized = sanitizeForbiddenPromises(bot, rawReply);
        List<String> triggeredRules = new ArrayList<>();

        boolean handoffSuggested = pipelineSuggestHandoff;
        boolean suggestTicket = pipelineSuggestTicket;
        String handoffReason = StringUtils.defaultString(pipelineHandoffReason);

        if (pipelineSuggestHandoff && StringUtils.isNotBlank(pipelineHandoffReason)) {
            triggeredRules.add(pipelineHandoffReason);
        }

        // 1. Low confidence check
        double lowThreshold = resolveLowScoreThreshold(bot);
        if (confidenceScore < lowThreshold) {
            handoffSuggested = true;
            triggeredRules.add("LOW_CONFIDENCE");
            if (StringUtils.isBlank(handoffReason)) {
                handoffReason = "LOW_CONFIDENCE";
            }
        }

        // 2. Consecutive dislikes check
        int maxDislikes = resolveMaxConsecutiveDislikes(bot);
        int consecutiveDislikes = countConsecutiveDislikes(ctx);
        if (consecutiveDislikes >= maxDislikes) {
            handoffSuggested = true;
            triggeredRules.add("CONSECUTIVE_DISLIKES");
            if (StringUtils.isBlank(handoffReason)) {
                handoffReason = "CONSECUTIVE_DISLIKES";
            }
        }

        if (handoffSuggested && !sanitized.contains("转人工") && !sanitized.contains("人工客服")) {
            sanitized = sanitized + "\n\n如需更精准的协助，您可以点击「转人工客服」由专属客服为您跟进处理。";
        }

        return PostCheckResult.builder()
                .sanitizedReply(sanitized)
                .handoffSuggested(handoffSuggested)
                .suggestTicket(suggestTicket)
                .handoffReason(handoffReason)
                .consecutiveDislikes(consecutiveDislikes)
                .triggeredRules(triggeredRules)
                .build();
    }

    private String sanitizeForbiddenPromises(CsBot bot, String rawReply) {
        String text = StringUtils.defaultString(rawReply);
        List<String> forbidden = csGuardrailService.resolveForbiddenPromises(bot);
        for (String phrase : forbidden) {
            if (StringUtils.isNotBlank(phrase) && text.contains(phrase)) {
                log.warn("Scrubbed forbidden promise phrase '{}' from AI reply", phrase);
                text = text.replace(phrase, "按商城官方政策核验后处理");
            }
        }
        return text;
    }

    private int countConsecutiveDislikes(CsSessionContext ctx) {
        if (ctx == null || ctx.getSession() == null || ctx.getSession().getId() == null || csMessageMapper == null) {
            return 0;
        }
        try {
            List<CsMessage> recentAi = csMessageMapper.selectList(new LambdaQueryWrapper<CsMessage>()
                    .eq(CsMessage::getSessionId, ctx.getSession().getId())
                    .eq(CsMessage::getSenderType, CsSenderTypeEnum.AI.getValue())
                    .eq(CsMessage::getIsDeleted, false)
                    .orderByDesc(CsMessage::getId)
                    .last("limit 6"));
            int count = 0;
            for (CsMessage msg : recentAi) {
                if (CsMessageFeedbackEnum.DISLIKE.getValue().equalsIgnoreCase(msg.getFeedback())) {
                    count++;
                } else {
                    break;
                }
            }
            return count;
        } catch (Exception e) {
            log.debug("Unable to check consecutive dislikes: {}", e.getMessage());
            return 0;
        }
    }

    private double resolveLowScoreThreshold(CsBot bot) {
        if (bot != null && bot.getHandoffPolicy() != null) {
            JsonNode node = bot.getHandoffPolicy().get("low_score_threshold");
            if (node != null && node.isNumber() && node.asDouble() > 0 && node.asDouble() <= 1.0) {
                return node.asDouble();
            }
        }
        return DEFAULT_LOW_SCORE_THRESHOLD;
    }

    private int resolveMaxConsecutiveDislikes(CsBot bot) {
        if (bot != null && bot.getHandoffPolicy() != null) {
            JsonNode node = bot.getHandoffPolicy().get("max_consecutive_dislikes");
            if (node != null && node.isInt() && node.asInt() > 0) {
                return node.asInt();
            }
        }
        return DEFAULT_MAX_CONSECUTIVE_DISLIKES;
    }
}
