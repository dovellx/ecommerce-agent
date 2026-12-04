package com.moyz.adi.cs.engine.pipeline;

import com.moyz.adi.common.enums.KbBizCategoryEnum;
import com.moyz.adi.common.rag.HybridSearchResult;
import com.moyz.adi.common.rag.HybridSearchService;
import com.moyz.adi.cs.card.CsCardPayloadBuilder;
import com.moyz.adi.cs.engine.CsModelResolver;
import com.moyz.adi.cs.engine.CsSessionContext;
import com.moyz.adi.cs.engine.guardrail.GuardrailResult;
import com.moyz.adi.cs.enums.CsMessageTypeEnum;
import com.moyz.adi.cs.enums.CsSkillGroupEnum;
import com.moyz.adi.cs.tool.CsEcommerceToolExecutor;
import com.moyz.adi.cs.tool.CsToolCallRecord;
import com.moyz.adi.ecommerce.dto.EcProductDto;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 售前导购子链路：商品检索工具 + 商品/促销知识库（PRODUCT / PROMOTION） -> 输出 {@code CARD_PRODUCT} 卡片。
 */
@Slf4j
@Service
public class PreSalePipeline {

    private static final Map<String, String> CATEGORY_HINTS = Map.ofEntries(
            Map.entry("耳机", "DIGITAL"),
            Map.entry("降噪", "DIGITAL"),
            Map.entry("手机", "DIGITAL"),
            Map.entry("充电宝", "DIGITAL"),
            Map.entry("移动电源", "DIGITAL"),
            Map.entry("笔记本", "DIGITAL"),
            Map.entry("数码", "DIGITAL"),
            Map.entry("羽绒服", "APPAREL"),
            Map.entry("卫衣", "APPAREL"),
            Map.entry("跑鞋", "APPAREL"),
            Map.entry("风衣", "APPAREL"),
            Map.entry("服饰", "APPAREL"),
            Map.entry("台灯", "HOME"),
            Map.entry("咖啡机", "HOME"),
            Map.entry("扫拖", "HOME"),
            Map.entry("扫地", "HOME"),
            Map.entry("电动牙刷", "HOME"),
            Map.entry("家电", "HOME"),
            Map.entry("车厘子", "FRESH"),
            Map.entry("牛排", "FRESH"),
            Map.entry("牛奶", "FRESH"),
            Map.entry("生鲜", "FRESH"),
            Map.entry("精华", "BEAUTY"),
            Map.entry("护肤", "BEAUTY"),
            Map.entry("美妆", "BEAUTY")
    );

    private static final List<String> KNOWN_PRODUCT_KEYWORDS = List.of(
            "降噪耳机", "耳机", "手机", "移动电源", "充电宝", "笔记本", "羽绒服", "卫衣", "跑鞋", "风衣",
            "护眼台灯", "台灯", "咖啡机", "扫拖机器人", "电动牙刷", "车厘子", "牛排", "鲜牛奶", "牛奶", "精华"
    );

    @Resource
    private CsEcommerceToolExecutor toolExecutor;

    @Resource
    private HybridSearchService hybridSearchService;

    @Resource
    private CsModelResolver csModelResolver;

    public PipelineResult execute(CsSessionContext ctx,
                                  GuardrailResult guardrail,
                                  List<String> botKbUuids,
                                  String memoryPromptBlock,
                                  List<CsToolCallRecord> auditLog) {
        String msg = StringUtils.trimToEmpty(ctx.getUserMessage());
        List<EcProductDto> products = new ArrayList<>();

        // 1. Direct product detail lookup by SPU or contextProductUuid
        if (guardrail != null && StringUtils.isNotBlank(guardrail.getExtractedSpuCode())) {
            try {
                EcProductDto detail = toolExecutor.getProductDetail(ctx, null, guardrail.getExtractedSpuCode(), auditLog);
                if (detail != null) {
                    products.add(detail);
                }
            } catch (Exception e) {
                log.debug("Product SPU lookup missed: {}", e.getMessage());
            }
        } else if (StringUtils.isNotBlank(ctx.getContextProductUuid()) && !containsOtherProductCue(msg)) {
            try {
                EcProductDto detail = toolExecutor.getProductDetail(ctx, ctx.getContextProductUuid(), null, auditLog);
                if (detail != null) {
                    products.add(detail);
                }
            } catch (Exception e) {
                log.debug("Context product lookup missed: {}", e.getMessage());
            }
        }

        // 2. Keyword + category product search
        if (products.isEmpty()) {
            String keyword = extractProductKeyword(msg);
            String category = inferCategory(msg);
            products = new ArrayList<>(toolExecutor.searchProducts(ctx, keyword, category, 4, auditLog));
            // Broaden search to category-only if keyword too narrow
            if (products.isEmpty() && StringUtils.isNotBlank(category)) {
                products = new ArrayList<>(toolExecutor.searchProducts(ctx, null, category, 4, auditLog));
            }
            // Final fallback: show top hot on-sale items
            if (products.isEmpty() && containsAny(msg, "推荐", "热门", "买什么", "有什么商品")) {
                products = new ArrayList<>(toolExecutor.searchProducts(ctx, null, null, 4, auditLog));
            }
        }

        // 3. Supplement with PRODUCT / PROMOTION KB Hybrid Search
        List<HybridSearchResult> kbHits = hybridSearchService.search(
                msg, botKbUuids, Set.of(KbBizCategoryEnum.PRODUCT, KbBizCategoryEnum.PROMOTION), 2, 0.55);
        List<Map<String, Object>> refSources = toRefSources(kbHits);
        double kbTopScore = kbHits.isEmpty() ? 0.0 : safeScore(kbHits.get(0).getConfidenceScore());

        List<PipelineResult.CardAttachment> cards = new ArrayList<>();
        if (!products.isEmpty()) {
            cards.add(new PipelineResult.CardAttachment(
                    CsMessageTypeEnum.CARD_PRODUCT,
                    CsCardPayloadBuilder.buildProductCard(
                            products.size() == 1 ? "商品详情参考" : "为您精选以下在售商品", products)
            ));
        }

        String factualContext = buildFactualContext(products, kbHits);
        String fallbackReply = buildDeterministicReply(products);
        String reply = csModelResolver.generateGroundedReply(
                ctx.getBot(), memoryPromptBlock, msg, factualContext, 0.4, fallbackReply);

        double confidence = !products.isEmpty() ? 0.92 : (!kbHits.isEmpty() ? Math.max(0.70, kbTopScore) : 0.45);
        return PipelineResult.builder()
                .replyText(reply)
                .cards(cards)
                .confidenceScore(confidence)
                .hitKb(!kbHits.isEmpty())
                .kbTopScore(kbTopScore)
                .refSources(refSources)
                .skillGroup(CsSkillGroupEnum.PRE_SALE.getValue())
                .build();
    }

    private String extractProductKeyword(String msg) {
        for (String kw : KNOWN_PRODUCT_KEYWORDS) {
            if (msg.contains(kw)) {
                return kw;
            }
        }
        String stripped = msg.replaceAll("(请问|帮我|推荐|一款|一个|适合|通勤的|有没有|多少钱|什么|好的|我想买|想买|的|吗|？|\\?)", "").trim();
        return stripped.length() >= 2 && stripped.length() <= 12 ? stripped : "";
    }

    private String inferCategory(String msg) {
        for (Map.Entry<String, String> entry : CATEGORY_HINTS.entrySet()) {
            if (msg.contains(entry.getKey())) {
                return entry.getValue();
            }
        }
        return null;
    }

    private boolean containsOtherProductCue(String msg) {
        for (String kw : KNOWN_PRODUCT_KEYWORDS) {
            if (msg.contains(kw)) {
                return true;
            }
        }
        return false;
    }

    private String buildFactualContext(List<EcProductDto> products, List<HybridSearchResult> kbHits) {
        StringBuilder sb = new StringBuilder();
        if (!products.isEmpty()) {
            sb.append("检索到的商城在售商品：\n");
            for (EcProductDto p : products) {
                sb.append(String.format("- %s（SPU:%s，品牌:%s，售价:¥%s，库存:%d，7天无理由:%s，质保:%d个月，卖点:%s）\n",
                        p.getTitle(), p.getSpuCode(), p.getBrand(),
                        p.getPrice() != null ? p.getPrice().toPlainString() : "0",
                        p.getStock() != null ? p.getStock() : 0,
                        Boolean.FALSE.equals(p.getSupport7dayReturn()) ? "不支持" : "支持",
                        p.getWarrantyMonths() != null ? p.getWarrantyMonths() : 0,
                        StringUtils.defaultString(p.getHighlights())));
            }
        } else {
            sb.append("未检索到匹配的在售商品。\n");
        }
        if (!kbHits.isEmpty()) {
            sb.append("\n参考商品/促销知识库：\n");
            for (HybridSearchResult h : kbHits) {
                sb.append("- ").append(h.getContent()).append("\n");
            }
        }
        return sb.toString();
    }

    private String buildDeterministicReply(List<EcProductDto> products) {
        if (products.isEmpty()) {
            return "抱歉，暂未在商城在售商品中找到完全匹配的款式。您可以补充说明商品品类、预算或使用场景（如降噪耳机、羽绒服、咖啡机、护眼台灯等），我再为您筛选推荐。";
        }
        if (products.size() == 1) {
            EcProductDto p = products.get(0);
            return String.format("为您找到「%s」（¥%s，当前库存 %d 件）。核心亮点：%s。%s已为您附上商品卡片方便查看规格详情。",
                    p.getTitle(),
                    p.getPrice() != null ? p.getPrice().toPlainString() : "0",
                    p.getStock() != null ? p.getStock() : 0,
                    StringUtils.defaultIfBlank(p.getHighlights(), "品质优选"),
                    Boolean.FALSE.equals(p.getSupport7dayReturn()) ? "温馨提示：该商品不支持7天无理由退货。" : "支持7天无理由退换货。");
        }
        String titles = products.stream()
                .limit(3)
                .map(p -> String.format("「%s」(¥%s)", p.getTitle(), p.getPrice() != null ? p.getPrice().toPlainString() : "0"))
                .collect(Collectors.joining("、"));
        return "根据您的需求，为您精选了以下在售商品：" + titles + "。详情参数与可选规格请查看下方商品推荐卡片，如有具体对比需求欢迎随时问我。";
    }

    private List<Map<String, Object>> toRefSources(List<HybridSearchResult> hits) {
        List<Map<String, Object>> list = new ArrayList<>();
        for (HybridSearchResult h : hits) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("kbUuid", StringUtils.defaultString(h.getKbUuid()));
            m.put("docUuid", StringUtils.defaultString(h.getDocUuid()));
            m.put("segmentUuid", StringUtils.defaultString(h.getSegmentUuid()));
            m.put("source", StringUtils.defaultString(h.getRetrievalSource()));
            m.put("score", safeScore(h.getConfidenceScore()));
            m.put("snippet", StringUtils.abbreviate(StringUtils.defaultString(h.getContent()), 120));
            list.add(m);
        }
        return list;
    }

    private double safeScore(Double v) {
        return v != null ? v : 0.0;
    }

    private boolean containsAny(String text, String... keywords) {
        for (String kw : keywords) {
            if (text.contains(kw)) {
                return true;
            }
        }
        return false;
    }
}
