package com.moyz.adi.cs.engine.router;

import com.moyz.adi.common.languagemodel.AbstractLLMService;
import com.moyz.adi.common.util.AdiStringUtil;
import com.moyz.adi.common.util.JsonUtil;
import com.moyz.adi.common.vo.ChatModelBuilderProperties;
import com.moyz.adi.cs.engine.CsModelResolver;
import com.moyz.adi.cs.engine.CsSessionContext;
import com.moyz.adi.cs.engine.guardrail.GuardrailResult;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.response.ChatResponse;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.Optional;

/**
 * L3 轻量意图路由服务：
 * <ol>
 *   <li>优先使用 {@code cs_bot.fast_model_id} 对应的轻量模型进行 JSON 结构化四分类（售前导购 / 售中查单物流 / 售后维权 / 规则政策问答）；</li>
 *   <li>当轻量模型未配置、不可用或响应不可解析时，自动回退至高精度确定性电商意图规则路由器，确保全链路稳定可用。</li>
 * </ol>
 */
@Slf4j
@Service
public class CsIntentRouterService {

    private static final String ROUTER_SYSTEM_PROMPT = """
            你是电商智能客服意图路由器。请将买家消息严格归类为以下 5 个枚举值之一，并仅返回 JSON：
            - PRE_SALE：售前导购（商品推荐、参数对比、尺码颜色、有没有货、适合什么人群、促销价格）
            - IN_SALE：售中查单物流（查我的订单、查快递物流进度、快递滞留催件、修改收货地址、取消未发货订单）
            - AFTER_SALE：售后维权（申请退货/退款/换货、商品破损/坏果/少件/发错货理赔、上传破损照片、查询售后进度）
            - POLICY_FAQ：规则政策问答（咨询商城通用政策：7天无理由条件、运费包邮、开发票、质保保修、VIP权益、退款时效）
            - CHITCHAT_OTHER：打招呼、感谢或与以上无关的问题

            输出严格为 JSON 对象（禁止 Markdown 包裹）：
            {"intent":"PRE_SALE|IN_SALE|AFTER_SALE|POLICY_FAQ|CHITCHAT_OTHER","confidence":0.95,"reason":"简要理由"}
            """;

    @Resource
    private CsModelResolver csModelResolver;

    public IntentRouteResult route(CsSessionContext ctx, GuardrailResult guardrail) {
        String text = ctx != null ? StringUtils.trimToEmpty(ctx.getUserMessage()) : "";
        boolean hasImages = ctx != null && ctx.getImageUrls() != null && !ctx.getImageUrls().isEmpty();

        // Strong multimodal signal: buyer uploaded damage/evidence photos during after-sale -> prioritize AFTER_SALE
        if (hasImages && containsAny(text, "破损", "坏", "漏", "发错", "少件", "退", "换", "赔", "质量", "面单", "")) {
            if (containsAny(text, "破损", "坏", "漏", "发错", "少件", "退", "换", "赔", "质量", "面单") || StringUtils.isBlank(text)) {
                return IntentRouteResult.builder()
                        .intent(CsIntentEnum.AFTER_SALE)
                        .confidence(0.96)
                        .reason("检测到买家上传商品/面单凭证图片，路由至售后维权 SOP")
                        .usedFastModel(false)
                        .routerModelName("MULTIMODAL_SIGNAL")
                        .build();
            }
        }

        // 1. Prefer cs_bot.fast_model_id
        Optional<AbstractLLMService> fastModelOpt = csModelResolver.resolveFastModel(ctx != null ? ctx.getBot() : null);
        if (fastModelOpt.isPresent()) {
            IntentRouteResult llmResult = tryClassifyWithFastModel(fastModelOpt.get(), ctx, guardrail);
            if (llmResult != null) {
                return llmResult;
            }
        }

        // 2. Deterministic rule-based fallback
        return classifyByRules(ctx, guardrail);
    }

    private IntentRouteResult tryClassifyWithFastModel(AbstractLLMService llmService,
                                                       CsSessionContext ctx,
                                                       GuardrailResult guardrail) {
        try {
            ChatModel chatModel = llmService.buildChatLLM(
                    ChatModelBuilderProperties.builder().temperature(0.1).build());
            StringBuilder userPrompt = new StringBuilder();
            userPrompt.append("买家消息：").append(ctx.getUserMessage()).append("\n");
            if (guardrail != null && StringUtils.isNotBlank(guardrail.getExtractedOrderNo())) {
                userPrompt.append("消息包含订单号：").append(guardrail.getExtractedOrderNo()).append("\n");
            }
            if (StringUtils.isNotBlank(ctx.getContextOrderNo())) {
                userPrompt.append("当前会话关联订单：").append(ctx.getContextOrderNo()).append("\n");
            }
            if (StringUtils.isNotBlank(ctx.getContextProductUuid())) {
                userPrompt.append("当前会话正在浏览商品UUID：").append(ctx.getContextProductUuid()).append("\n");
            }
            if (ctx.getImageUrls() != null && !ctx.getImageUrls().isEmpty()) {
                userPrompt.append("附带图片数量：").append(ctx.getImageUrls().size()).append("\n");
            }

            ChatResponse response = chatModel.chat(List.of(
                    SystemMessage.from(ROUTER_SYSTEM_PROMPT),
                    UserMessage.from(userPrompt.toString())
            ));
            if (response == null || response.aiMessage() == null || StringUtils.isBlank(response.aiMessage().text())) {
                return null;
            }
            String cleaned = AdiStringUtil.removeCodeBlock(response.aiMessage().text()).trim();
            JsonNode root = JsonUtil.toJsonNode(cleaned);
            if (root == null || root.isMissingNode()) {
                return null;
            }
            CsIntentEnum intent = CsIntentEnum.fromValue(root.path("intent").asText(""));
            if (intent == null) {
                return null;
            }
            double confidence = root.path("confidence").asDouble(0.85);
            String reason = root.path("reason").asText("轻量模型意图分类");
            String modelName = llmService.getAiModel() != null ? llmService.getAiModel().getName() : "fast-model";
            return IntentRouteResult.builder()
                    .intent(intent)
                    .confidence(Math.max(0.0, Math.min(1.0, confidence)))
                    .reason(reason)
                    .usedFastModel(true)
                    .routerModelName(modelName)
                    .build();
        } catch (Exception e) {
            log.warn("Fast model intent classification failed, falling back to rule router: {}", e.getMessage());
            return null;
        }
    }

    IntentRouteResult classifyByRules(CsSessionContext ctx, GuardrailResult guardrail) {
        String text = ctx != null ? StringUtils.trimToEmpty(ctx.getUserMessage()) : "";
        String lower = text.toLowerCase();
        boolean hasOrderNo = (guardrail != null && StringUtils.isNotBlank(guardrail.getExtractedOrderNo()))
                || (ctx != null && StringUtils.isNotBlank(ctx.getContextOrderNo()));
        boolean hasAfterSaleNo = guardrail != null && StringUtils.isNotBlank(guardrail.getExtractedAfterSaleNo());
        boolean hasSpu = guardrail != null && StringUtils.isNotBlank(guardrail.getExtractedSpuCode());

        // Policy questions explicitly asking about rules (without a specific order action)
        boolean policyQuestionCue = containsAny(lower,
                "政策", "规则", "条件", "标准", "怎么算", "满多少包邮", "包邮", "发票", "增值税",
                "质保", "保修", "vip权益", "会员权益", "运费险", "价保", "多久到账", "退到哪里", "多久发货", "默认发什么快递");
        boolean personalActionCue = containsAny(lower,
                "帮我退", "我要退", "申请退", "申请换", "申请售后", "我要换货", "我要退款", "坏了", "破损", "发错货", "少件", "理赔",
                "取消订单", "帮我取消", "改地址", "修改地址", "修改收货地址", "查一下我的订单", "我的订单", "查物流", "快递到哪", "物流进度", "滞留", "催件");

        // 1. After-sale intent (highest priority when concrete after-sale request or evidence)
        if (hasAfterSaleNo || containsAny(lower,
                "申请退货", "申请退款", "申请换货", "申请售后", "我要退货", "我要退款", "我要换货", "帮我退货", "帮我退款",
                "破损", "碎了", "摔坏", "坏果", "变质", "发错货", "少件", "漏发", "质量问题", "理赔", "售后进度")
                || (hasOrderNo && containsAny(lower, "退货", "退款", "换货", "售后"))) {
            return ruleResult(CsIntentEnum.AFTER_SALE, 0.91, "规则命中售后维权/退换货意图");
        }

        // 2. In-sale order / logistics / cancel / address change intent
        if (containsAny(lower,
                "取消订单", "帮我取消", "不要了取消", "改地址", "修改地址", "修改收货地址", "改收件", "换地址", "地址改", "新地址",
                "查订单", "我的订单", "近期订单", "订单状态", "查物流", "物流", "快递到哪", "发货了吗", "单号", "滞留", "催件", "丢件")
                || (hasOrderNo && !policyQuestionCue)) {
            return ruleResult(CsIntentEnum.IN_SALE, 0.90, "规则命中售中查单/物流/改址/取消意图");
        }

        // 3. Policy & FAQ intent
        if (policyQuestionCue && !personalActionCue) {
            return ruleResult(CsIntentEnum.POLICY_FAQ, 0.89, "规则命中商城政策规则问答意图");
        }
        if (containsAny(lower, "7天无理由", "七天无理由", "能不能退", "可以退货吗", "支持退货吗", "运费谁承担")) {
            return ruleResult(CsIntentEnum.POLICY_FAQ, 0.87, "规则命中退换货政策咨询意图");
        }

        // 4. Pre-sale shopping guide intent
        if (hasSpu
                || (ctx != null && StringUtils.isNotBlank(ctx.getContextProductUuid()) && !personalActionCue)
                || containsAny(lower,
                "推荐", "买什么", "哪款", "对比", "参数", "尺码", "规格", "库存", "有货吗", "多少钱", "价格", "优惠",
                "耳机", "手机", "电脑", "移动电源", "充电宝", "羽绒服", "卫衣", "跑鞋", "台灯", "咖啡机", "扫拖机器人",
                "电动牙刷", "车厘子", "牛排", "牛奶", "精华", "护肤", "数码", "家电", "生鲜")) {
            return ruleResult(CsIntentEnum.PRE_SALE, 0.88, "规则命中售前导购/商品咨询意图");
        }

        // 5. Fallback chitchat or general policy lookup
        if (containsAny(lower, "你好", "您好", "在吗", "hi", "hello", "谢谢", "感谢", "再见", "拜拜")) {
            return ruleResult(CsIntentEnum.CHITCHAT_OTHER, 0.85, "规则命中礼貌寒暄");
        }
        return ruleResult(CsIntentEnum.POLICY_FAQ, 0.62, "未命中强业务关键词，默认进入政策知识库检索");
    }

    private IntentRouteResult ruleResult(CsIntentEnum intent, double confidence, String reason) {
        return IntentRouteResult.builder()
                .intent(intent)
                .confidence(confidence)
                .reason(reason)
                .usedFastModel(false)
                .routerModelName("RULE_FALLBACK")
                .build();
    }

    private boolean containsAny(String text, String... keywords) {
        if (StringUtils.isBlank(text)) {
            return false;
        }
        for (String kw : keywords) {
            if (StringUtils.isNotBlank(kw) && text.contains(kw)) {
                return true;
            }
        }
        return false;
    }
}
