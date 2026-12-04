package com.moyz.adi.cs.engine.guardrail;

import com.moyz.adi.cs.engine.CsSessionContext;
import com.moyz.adi.cs.entity.CsBot;
import com.moyz.adi.cs.enums.CsSkillGroupEnum;
import com.moyz.adi.cs.enums.CsVipLevelEnum;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * L1 前置护栏与信号探测：
 * <ol>
 *   <li>敏感词/违禁内容拦截；</li>
 *   <li>显式转人工关键词探测（读取 {@code cs_bot.handoff_policy.explicit_keywords}）；</li>
 *   <li>愤怒/投诉负向情绪打分与强转人工触发；</li>
 *   <li>订单号（{@code ORD...}）、售后单号（{@code AS...}）、商品编码（{@code SPU-...}）精准抽取。</li>
 * </ol>
 */
@Service
public class CsGuardrailService {

    private static final Pattern ORDER_NO_PATTERN = Pattern.compile("\\b(ORD\\d{8,20})\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern AFTER_SALE_NO_PATTERN = Pattern.compile("\\b(AS\\d{8,20})\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern SPU_CODE_PATTERN = Pattern.compile("\\b(SPU-[A-Z]{2,6}-\\d{2,6})\\b", Pattern.CASE_INSENSITIVE);

    private static final List<String> DEFAULT_SENSITIVE_WORDS = List.of(
            "刷单返现", "洗钱", "赌博网站", "色情服务", "诈骗转账", "买卖枪支", "冰毒"
    );

    private static final List<String> DEFAULT_EXPLICIT_HANDOFF_KEYWORDS = List.of(
            "转人工", "人工客服", "找人工", "人工服务", "人工坐席", "接人工", "投诉", "12315", "消费者协会"
    );

    private static final List<String> STRONG_NEGATIVE_WORDS = List.of(
            "骗子", "欺诈", "假货", "垃圾商家", "黑心", "气死我了", "投诉到底", "工商局", "报警", "起诉", "差评到底", "太垃圾", "滚出来"
    );

    private static final List<String> MILD_NEGATIVE_WORDS = List.of(
            "失望", "太慢", "不满意", "生气", "无语", "催了", "怎么还没", "破损", "坏了", "发错", "少件", "滞留"
    );

    private static final List<String> POSITIVE_WORDS = List.of(
            "谢谢", "感谢", "不错", "满意", "好用", "点赞", "辛苦"
    );

    public GuardrailResult inspect(CsSessionContext ctx) {
        String text = ctx != null ? StringUtils.trimToEmpty(ctx.getUserMessage()) : "";
        CsBot bot = ctx != null ? ctx.getBot() : null;
        String lower = text.toLowerCase();

        // 1. Entity extraction (always run first)
        String orderNo = extractFirst(ORDER_NO_PATTERN, text);
        String afterSaleNo = extractFirst(AFTER_SALE_NO_PATTERN, text);
        String spuCode = extractFirst(SPU_CODE_PATTERN, text);
        boolean hasImages = ctx != null && ctx.getImageUrls() != null && !ctx.getImageUrls().isEmpty();

        // 2. Sensitive filter
        if (isSensitiveFilterEnabled(bot)) {
            List<String> sensitiveWords = resolveSensitiveWords(bot);
            for (String sw : sensitiveWords) {
                if (StringUtils.isNotBlank(sw) && lower.contains(sw.toLowerCase())) {
                    return GuardrailResult.builder()
                            .sensitiveBlocked(true)
                            .sensitiveReply("抱歉，您的消息包含平台禁止讨论的敏感或违规内容，无法继续处理。如有正规商城订单或商品咨询，欢迎重新提问。")
                            .sentimentScore(0.0)
                            .extractedOrderNo(orderNo)
                            .extractedAfterSaleNo(afterSaleNo)
                            .extractedSpuCode(spuCode)
                            .matchedKeywords(List.of(sw))
                            .build();
                }
            }
        }

        // 3. Sentiment scoring
        double sentiment = scoreSentiment(text);
        List<String> matchedKeywords = new ArrayList<>();

        // 4. Explicit handoff keywords
        boolean explicitHit = false;
        for (String kw : resolveExplicitHandoffKeywords(bot)) {
            if (StringUtils.isNotBlank(kw) && lower.contains(kw.toLowerCase())) {
                matchedKeywords.add(kw);
                explicitHit = true;
            }
        }

        boolean sentimentHandoffEnabled = isSentimentHandoffEnabled(bot);
        boolean angryHit = sentimentHandoffEnabled && sentiment <= -0.65D;
        if (angryHit) {
            for (String w : STRONG_NEGATIVE_WORDS) {
                if (lower.contains(w)) {
                    matchedKeywords.add(w);
                }
            }
        }

        boolean forceHandoff = explicitHit || angryHit;
        String handoffReason = "";
        if (explicitHit) {
            handoffReason = matchedKeywords.stream().anyMatch(k -> k.contains("投诉") || k.contains("12315"))
                    ? "COMPLAINT_ESCALATION"
                    : "EXPLICIT_REQUEST";
        } else if (angryHit) {
            handoffReason = "NEGATIVE_SENTIMENT";
        }

        String skillGroup = resolveSkillGroup(ctx, text, forceHandoff, handoffReason);
        boolean personalActionPhrase = containsAny(lower,
                "取消订单", "帮我取消", "改地址", "修改地址", "修改收货地址", "地址改", "新地址",
                "我要退货", "我要退款", "我要换货", "帮我退货", "帮我退款", "帮我退",
                "申请退货", "申请退款", "申请换货", "申请售后");
        boolean actionSignal = StringUtils.isNotBlank(orderNo)
                || StringUtils.isNotBlank(afterSaleNo)
                || hasImages
                || personalActionPhrase;

        return GuardrailResult.builder()
                .sensitiveBlocked(false)
                .forceHandoff(forceHandoff)
                .handoffReason(handoffReason)
                .recommendedSkillGroup(skillGroup)
                .sentimentScore(sentiment)
                .extractedOrderNo(orderNo)
                .extractedAfterSaleNo(afterSaleNo)
                .extractedSpuCode(spuCode)
                .hasDamageOrActionSignal(actionSignal)
                .matchedKeywords(matchedKeywords)
                .build();
    }

    public List<String> resolveForbiddenPromises(CsBot bot) {
        Set<String> result = new LinkedHashSet<>(List.of("无条件全额赔付", "私下转账", "加微信私下返现"));
        if (bot != null && bot.getGuardrailConfig() != null) {
            JsonNode arr = bot.getGuardrailConfig().get("forbidden_promises");
            if (arr != null && arr.isArray()) {
                for (JsonNode item : arr) {
                    if (item != null && !item.isNull() && StringUtils.isNotBlank(item.asText())) {
                        result.add(item.asText().trim());
                    }
                }
            }
        }
        return new ArrayList<>(result);
    }

    private double scoreSentiment(String text) {
        if (StringUtils.isBlank(text)) {
            return 0.0;
        }
        double score = 0.0;
        String lower = text.toLowerCase();
        for (String w : STRONG_NEGATIVE_WORDS) {
            if (lower.contains(w)) {
                score -= 0.70;
            }
        }
        for (String w : MILD_NEGATIVE_WORDS) {
            if (lower.contains(w)) {
                score -= 0.20;
            }
        }
        for (String w : POSITIVE_WORDS) {
            if (lower.contains(w)) {
                score += 0.25;
            }
        }
        // Multiple exclamation marks amplify negative tone
        long exclamations = text.chars().filter(c -> c == '!' || c == '！').count();
        if (score < 0 && exclamations >= 2) {
            score -= 0.15;
        }
        return Math.max(-1.0, Math.min(1.0, Math.round(score * 100.0) / 100.0));
    }

    private String resolveSkillGroup(CsSessionContext ctx, String text, boolean forceHandoff, String reason) {
        if (ctx != null && CsVipLevelEnum.VIP.getValue().equalsIgnoreCase(ctx.getVipLevel())) {
            return CsSkillGroupEnum.VIP.getValue();
        }
        if (forceHandoff && ("COMPLAINT_ESCALATION".equals(reason) || "NEGATIVE_SENTIMENT".equals(reason))) {
            return CsSkillGroupEnum.AFTER_SALE.getValue();
        }
        if (containsAny(text, "退货", "退款", "换货", "破损", "坏果", "理赔", "投诉", "售后")) {
            return CsSkillGroupEnum.AFTER_SALE.getValue();
        }
        if (containsAny(text, "推荐", "买什么", "尺码", "参数", "有货", "优惠")) {
            return CsSkillGroupEnum.PRE_SALE.getValue();
        }
        return CsSkillGroupEnum.GENERAL.getValue();
    }

    private boolean isSensitiveFilterEnabled(CsBot bot) {
        if (bot == null || bot.getGuardrailConfig() == null) {
            return true;
        }
        JsonNode flag = bot.getGuardrailConfig().get("enable_sensitive_filter");
        return flag == null || flag.isNull() || flag.asBoolean(true);
    }

    private boolean isSentimentHandoffEnabled(CsBot bot) {
        if (bot == null || bot.getHandoffPolicy() == null) {
            return true;
        }
        JsonNode flag = bot.getHandoffPolicy().get("enable_sentiment_handoff");
        return flag == null || flag.isNull() || flag.asBoolean(true);
    }

    private List<String> resolveSensitiveWords(CsBot bot) {
        Set<String> words = new LinkedHashSet<>(DEFAULT_SENSITIVE_WORDS);
        if (bot != null && bot.getGuardrailConfig() != null) {
            JsonNode arr = bot.getGuardrailConfig().get("sensitive_words");
            if (arr != null && arr.isArray()) {
                for (JsonNode item : arr) {
                    if (item != null && !item.isNull() && StringUtils.isNotBlank(item.asText())) {
                        words.add(item.asText().trim());
                    }
                }
            }
        }
        return new ArrayList<>(words);
    }

    private List<String> resolveExplicitHandoffKeywords(CsBot bot) {
        Set<String> words = new LinkedHashSet<>(DEFAULT_EXPLICIT_HANDOFF_KEYWORDS);
        if (bot != null && bot.getHandoffPolicy() != null) {
            JsonNode arr = bot.getHandoffPolicy().get("explicit_keywords");
            if (arr != null && arr.isArray()) {
                for (JsonNode item : arr) {
                    if (item != null && !item.isNull() && StringUtils.isNotBlank(item.asText())) {
                        words.add(item.asText().trim());
                    }
                }
            }
        }
        return new ArrayList<>(words);
    }

    private String extractFirst(Pattern pattern, String text) {
        if (StringUtils.isBlank(text)) {
            return null;
        }
        Matcher matcher = pattern.matcher(text);
        return matcher.find() ? matcher.group(1).toUpperCase() : null;
    }

    private boolean containsAny(String text, String... keywords) {
        if (StringUtils.isBlank(text)) {
            return false;
        }
        for (String kw : keywords) {
            if (text.contains(kw)) {
                return true;
            }
        }
        return false;
    }
}
