package com.moyz.adi.cs.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.moyz.adi.common.dto.DocumentSegmentQuestionEditReq;
import com.moyz.adi.common.entity.DocumentSegment;
import com.moyz.adi.common.entity.DocumentSegmentQuestion;
import com.moyz.adi.common.entity.KbDocument;
import com.moyz.adi.common.entity.KnowledgeBase;
import com.moyz.adi.common.entity.User;
import com.moyz.adi.common.enums.EmbeddingStatusEnum;
import com.moyz.adi.common.enums.ErrorEnum;
import com.moyz.adi.common.enums.GraphicalStatusEnum;
import com.moyz.adi.common.enums.SegmentModeEnum;
import com.moyz.adi.common.exception.BaseException;
import com.moyz.adi.common.service.DocumentSegmentManageService;
import com.moyz.adi.common.service.DocumentSegmentService;
import com.moyz.adi.common.service.KbDocumentService;
import com.moyz.adi.common.service.KnowledgeBaseService;
import com.moyz.adi.common.util.JsonUtil;
import com.moyz.adi.common.util.UuidUtil;
import com.moyz.adi.cs.dto.CsMessageResp;
import com.moyz.adi.cs.dto.CsMissedQuestionClusterResp;
import com.moyz.adi.cs.dto.CsPromoteFaqReq;
import com.moyz.adi.cs.dto.CsPromoteFaqResp;
import com.moyz.adi.cs.dto.CsQualitySessionItemResp;
import com.moyz.adi.cs.dto.CsQualitySessionSearchReq;
import com.moyz.adi.cs.entity.CsBot;
import com.moyz.adi.cs.entity.CsCustomer;
import com.moyz.adi.cs.entity.CsMessage;
import com.moyz.adi.cs.entity.CsSession;
import com.moyz.adi.cs.enums.CsMessageFeedbackEnum;
import com.moyz.adi.cs.enums.CsMessageTypeEnum;
import com.moyz.adi.cs.enums.CsSenderTypeEnum;
import com.moyz.adi.cs.mapper.CsMessageMapper;
import com.moyz.adi.cs.mapper.CsSessionMapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 会话质检复盘与知识飞轮服务：
 * <ul>
 *   <li>按差评（CSAT ≤ 2）、点踩（DISLIKE）、低置信度（&lt; 0.55）、未命中知识库筛选历史会话并查看完整对话明细；</li>
 *   <li>聚合高频未命中/差评买家问题 Top N；</li>
 *   <li>支持运营/坐席一键沉淀为指定知识库的 FAQ 问答对并触发向量索引，形成「线上未命中 → 质检沉淀 → 向量入库 → 下次直接命中」的知识飞轮闭环。</li>
 * </ul>
 */
@Slf4j
@Service
public class CsQualityInspectionService {

    public static final double LOW_CONFIDENCE_THRESHOLD = 0.55;
    private static final String DEFAULT_FLYWHEEL_DOC_TITLE = "客服质检与知识飞轮 FAQ 沉淀库";
    private static final Pattern NORMALIZE_PATTERN = Pattern.compile("[\\s\\p{Punct}，。？！、；：“”‘’（）【】《》—…]+");

    @Resource
    private CsSessionMapper csSessionMapper;

    @Resource
    private CsMessageMapper csMessageMapper;

    @Resource
    private CsCustomerService csCustomerService;

    @Resource
    private CsMessageService csMessageService;

    @Resource
    private CsBotService csBotService;

    @Resource
    private KnowledgeBaseService knowledgeBaseService;

    @Resource
    private KbDocumentService kbDocumentService;

    @Resource
    private DocumentSegmentService documentSegmentService;

    @Resource
    private DocumentSegmentManageService documentSegmentManageService;

    /**
     * 按质检维度分页筛选历史会话（差评 / 点踩 / 低置信度 / 未命中知识库 / 关键词）。
     */
    public Page<CsQualitySessionItemResp> searchQualitySessions(CsQualitySessionSearchReq req, int currentPage, int pageSize) {
        int safePage = Math.max(1, currentPage);
        int safeSize = Math.min(100, Math.max(1, pageSize));
        int days = req != null && req.getDays() != null ? Math.min(180, Math.max(1, req.getDays())) : 30;
        LocalDateTime since = LocalDateTime.now().minusDays(days);

        LambdaQueryWrapper<CsSession> sessionWrapper = new LambdaQueryWrapper<CsSession>()
                .eq(CsSession::getIsDeleted, false)
                .ge(CsSession::getCreateTime, since)
                .orderByDesc(CsSession::getLastMessageTime)
                .orderByDesc(CsSession::getId);

        if (req != null) {
            if (StringUtils.isNotBlank(req.getIntentCategory())) {
                sessionWrapper.eq(CsSession::getIntentCategory, req.getIntentCategory().trim());
            }
            if (StringUtils.isNotBlank(req.getStatus())) {
                sessionWrapper.eq(CsSession::getStatus, req.getStatus().trim());
            }
            if ("LOW_CSAT".equalsIgnoreCase(req.getFilterType())) {
                sessionWrapper.isNotNull(CsSession::getCsatScore).le(CsSession::getCsatScore, 2);
            }
        }

        List<CsSession> candidateSessions = csSessionMapper.selectList(sessionWrapper);
        if (candidateSessions.isEmpty()) {
            return new Page<>(safePage, safeSize, 0);
        }

        List<Long> sessionIds = candidateSessions.stream().map(CsSession::getId).toList();
        List<CsMessage> allMsgs = csMessageMapper.selectList(new LambdaQueryWrapper<CsMessage>()
                .in(CsMessage::getSessionId, sessionIds)
                .eq(CsMessage::getIsDeleted, false));

        Map<Long, List<CsMessage>> msgBySession = allMsgs.stream()
                .collect(Collectors.groupingBy(CsMessage::getSessionId));

        // Batch load customer profiles
        Map<String, CsCustomer> customerMap = new HashMap<>();
        if (csCustomerService != null) {
            Set<String> cUuids = candidateSessions.stream()
                    .map(CsSession::getCustomerUuid)
                    .filter(StringUtils::isNotBlank)
                    .collect(Collectors.toSet());
            if (!cUuids.isEmpty()) {
                for (CsCustomer c : csCustomerService.lambdaQuery()
                        .in(CsCustomer::getUuid, cUuids)
                        .eq(CsCustomer::getIsDeleted, false)
                        .list()) {
                    customerMap.put(c.getUuid(), c);
                }
            }
        }

        String filterType = req != null ? StringUtils.trimToEmpty(req.getFilterType()).toUpperCase(Locale.ROOT) : "ALL";
        String keyword = req != null ? StringUtils.trimToEmpty(req.getKeyword()).toLowerCase(Locale.ROOT) : "";

        List<CsQualitySessionItemResp> matched = new ArrayList<>();
        for (CsSession s : candidateSessions) {
            List<CsMessage> msgs = msgBySession.getOrDefault(s.getId(), List.of());
            int dislikeCount = 0;
            int kbMissedCount = 0;
            Double minKbScore = null;
            boolean hasLowConfidence = false;
            boolean keywordMatched = keyword.isEmpty();

            for (CsMessage m : msgs) {
                if (CsMessageFeedbackEnum.DISLIKE.getValue().equals(m.getFeedback())) {
                    dislikeCount++;
                }
                if (isEvaluatedAiTextReply(m)) {
                    boolean hitKb = Boolean.TRUE.equals(m.getIsHitKb());
                    double kbScore = m.getKbTopScore() != null ? m.getKbTopScore().doubleValue() : 0.0;
                    if (!hitKb) {
                        kbMissedCount++;
                    }
                    if (minKbScore == null || kbScore < minKbScore) {
                        minKbScore = kbScore;
                    }
                    double conf = extractConfidenceScore(m, kbScore);
                    if (conf < LOW_CONFIDENCE_THRESHOLD) {
                        hasLowConfidence = true;
                    }
                }
                if (!keywordMatched && StringUtils.containsIgnoreCase(m.getContent(), keyword)) {
                    keywordMatched = true;
                }
            }

            CsCustomer c = customerMap.get(s.getCustomerUuid());
            if (!keywordMatched) {
                if (StringUtils.containsIgnoreCase(s.getTitle(), keyword)
                        || StringUtils.containsIgnoreCase(s.getContextOrderNo(), keyword)
                        || StringUtils.containsIgnoreCase(s.getCsatComment(), keyword)
                        || (c != null && (StringUtils.containsIgnoreCase(c.getNickname(), keyword)
                        || StringUtils.containsIgnoreCase(c.getExternalBuyerId(), keyword)))) {
                    keywordMatched = true;
                }
            }
            if (!keywordMatched) {
                continue;
            }

            boolean passesFilter = switch (filterType) {
                case "LOW_CSAT" -> s.getCsatScore() != null && s.getCsatScore() <= 2;
                case "DISLIKED" -> dislikeCount > 0;
                case "LOW_CONFIDENCE" -> hasLowConfidence;
                case "KB_MISSED" -> kbMissedCount > 0;
                default -> true;
            };
            if (!passesFilter) {
                continue;
            }

            matched.add(CsQualitySessionItemResp.builder()
                    .sessionUuid(s.getUuid())
                    .customerUuid(s.getCustomerUuid())
                    .customerNickname(c != null ? StringUtils.defaultString(c.getNickname()) : "")
                    .buyerId(c != null ? StringUtils.defaultString(c.getExternalBuyerId()) : "")
                    .title(StringUtils.defaultString(s.getTitle()))
                    .status(s.getStatus())
                    .intentCategory(StringUtils.defaultString(s.getIntentCategory()))
                    .skillGroup(StringUtils.defaultString(s.getSkillGroup()))
                    .csatScore(s.getCsatScore())
                    .csatComment(StringUtils.defaultString(s.getCsatComment()))
                    .firstResponseMs(s.getFirstResponseMs())
                    .messageCount(msgs.size())
                    .dislikeCount(dislikeCount)
                    .kbMissedCount(kbMissedCount)
                    .minKbScore(minKbScore)
                    .handoffReason(StringUtils.defaultString(s.getHandoffReason()))
                    .aiSummary(StringUtils.defaultString(s.getAiSummary()))
                    .lastMessageTime(s.getLastMessageTime())
                    .createTime(s.getCreateTime())
                    .build());
        }

        int total = matched.size();
        int from = Math.min((safePage - 1) * safeSize, total);
        int to = Math.min(from + safeSize, total);
        Page<CsQualitySessionItemResp> page = new Page<>(safePage, safeSize, total);
        page.setRecords(matched.subList(from, to));
        return page;
    }

    /**
     * 查看质检会话的完整消息记录。
     */
    public List<CsMessageResp> listSessionMessagesForQa(String sessionUuid) {
        CsSession session = csSessionMapper.selectOne(new LambdaQueryWrapper<CsSession>()
                .eq(CsSession::getUuid, StringUtils.trimToEmpty(sessionUuid))
                .eq(CsSession::getIsDeleted, false));
        if (session == null) {
            throw new BaseException(ErrorEnum.A_DATA_NOT_FOUND.getCode(), "会话不存在: " + sessionUuid);
        }
        List<CsMessage> msgs = csMessageMapper.selectList(new LambdaQueryWrapper<CsMessage>()
                .eq(CsMessage::getSessionId, session.getId())
                .eq(CsMessage::getIsDeleted, false)
                .orderByAsc(CsMessage::getId));
        return msgs.stream().map(csMessageService::toResp).toList();
    }

    /**
     * 聚合高频未命中 / 点踩 / 低置信度买家问题 Top N（知识飞轮待沉淀清单）。
     */
    public List<CsMissedQuestionClusterResp> aggregateMissedQuestions(Integer daysRaw, Integer topNRaw) {
        int days = daysRaw == null ? 30 : Math.min(180, Math.max(1, daysRaw));
        int topN = topNRaw == null ? 20 : Math.min(100, Math.max(1, topNRaw));
        LocalDateTime since = LocalDateTime.now().minusDays(days);

        List<CsMessage> messages = csMessageMapper.selectList(new LambdaQueryWrapper<CsMessage>()
                .eq(CsMessage::getIsDeleted, false)
                .ge(CsMessage::getCreateTime, since)
                .orderByAsc(CsMessage::getSessionId)
                .orderByAsc(CsMessage::getId));

        Map<Long, List<CsMessage>> bySession = messages.stream()
                .collect(Collectors.groupingBy(CsMessage::getSessionId, LinkedHashMap::new, Collectors.toList()));

        Map<String, QuestionCluster> clusters = new LinkedHashMap<>();

        for (List<CsMessage> sessionMsgs : bySession.values()) {
            CsMessage lastCustomerMsg = null;
            for (int i = 0; i < sessionMsgs.size(); i++) {
                CsMessage m = sessionMsgs.get(i);
                if (CsSenderTypeEnum.CUSTOMER.getValue().equals(m.getSenderType())
                        && CsMessageTypeEnum.TEXT.getValue().equals(m.getMsgType())
                        && StringUtils.isNotBlank(m.getContent())) {
                    lastCustomerMsg = m;
                    continue;
                }
                if (lastCustomerMsg == null || !isEvaluatedAiTextReply(m)) {
                    continue;
                }

                boolean disliked = CsMessageFeedbackEnum.DISLIKE.getValue().equals(m.getFeedback());
                boolean kbMissed = !Boolean.TRUE.equals(m.getIsHitKb());
                double kbScore = m.getKbTopScore() != null ? m.getKbTopScore().doubleValue() : 0.0;
                double conf = extractConfidenceScore(m, kbScore);
                boolean lowConf = conf < LOW_CONFIDENCE_THRESHOLD;

                if (!disliked && !kbMissed && !lowConf) {
                    continue;
                }

                String rawQuestion = lastCustomerMsg.getContent().trim();
                String key = normalizeQuestionKey(rawQuestion);
                if (key.length() < 2) {
                    continue;
                }

                // Look ahead for a subsequent human agent reply in the same session to prefill standard answer
                String agentReply = findNextAgentReply(sessionMsgs, i + 1);
                boolean promoted = m.getPayload() != null && m.getPayload().path("promotedToFaq").asBoolean(false);

                QuestionCluster cluster = clusters.computeIfAbsent(key, k -> new QuestionCluster(k, rawQuestion));
                cluster.occurrenceCount++;
                if (disliked) {
                    cluster.dislikeCount++;
                }
                if (kbMissed) {
                    cluster.missedCount++;
                }
                if (lowConf) {
                    cluster.lowConfidenceCount++;
                }
                cluster.kbScoreSum += kbScore;
                if (promoted) {
                    cluster.alreadyPromoted = true;
                }
                if (cluster.lastSeenAt == null || (m.getCreateTime() != null && m.getCreateTime().isAfter(cluster.lastSeenAt))) {
                    cluster.lastSeenAt = m.getCreateTime();
                    cluster.sampleSessionUuid = m.getSessionUuid();
                    cluster.sampleCustomerMessageUuid = lastCustomerMsg.getUuid();
                    cluster.sampleAiMessageUuid = m.getUuid();
                    cluster.sampleAiReply = StringUtils.abbreviate(m.getContent(), 300);
                }
                if (StringUtils.isBlank(cluster.sampleAgentReply) && StringUtils.isNotBlank(agentReply)) {
                    cluster.sampleAgentReply = StringUtils.abbreviate(agentReply, 500);
                }
                // Consume lastCustomerMsg for this AI turn
                lastCustomerMsg = null;
            }
        }

        return clusters.values().stream()
                .sorted(Comparator
                        .comparingInt((QuestionCluster c) -> c.dislikeCount * 3 + c.occurrenceCount * 2 + c.lowConfidenceCount)
                        .reversed()
                        .thenComparing(c -> c.lastSeenAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(topN)
                .map(c -> CsMissedQuestionClusterResp.builder()
                        .clusterKey(c.key)
                        .question(c.representativeQuestion)
                        .occurrenceCount(c.occurrenceCount)
                        .dislikeCount(c.dislikeCount)
                        .missedCount(c.missedCount)
                        .lowConfidenceCount(c.lowConfidenceCount)
                        .avgKbScore(c.occurrenceCount > 0
                                ? Math.round((c.kbScoreSum / c.occurrenceCount) * 10000.0) / 10000.0
                                : 0.0)
                        .sampleSessionUuid(StringUtils.defaultString(c.sampleSessionUuid))
                        .sampleCustomerMessageUuid(StringUtils.defaultString(c.sampleCustomerMessageUuid))
                        .sampleAiMessageUuid(StringUtils.defaultString(c.sampleAiMessageUuid))
                        .sampleAiReply(StringUtils.defaultString(c.sampleAiReply))
                        .sampleAgentReply(StringUtils.defaultString(c.sampleAgentReply))
                        .alreadyPromoted(c.alreadyPromoted)
                        .lastSeenAt(c.lastSeenAt)
                        .build())
                .toList();
    }

    /**
     * 知识飞轮核心闭环：一键将质检发现的未命中问题 / 坐席优质回复沉淀为指定知识库的 QA 问答对并触发向量索引。
     */
    @Transactional(rollbackFor = Exception.class)
    public CsPromoteFaqResp promoteToFaq(User operator, CsPromoteFaqReq req) {
        if (req == null || StringUtils.isBlank(req.getQuestion()) || StringUtils.isBlank(req.getAnswer())) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "标准问题与标准答案均不能为空");
        }

        KnowledgeBase kb = resolveTargetKnowledgeBase(req.getKbUuid());
        KbDocument qaDoc = resolveOrCreateQaDocument(kb, req.getDocUuid());

        String primaryQuestion = req.getQuestion().trim();
        String answerContent = req.getAnswer().trim();

        DocumentSegmentQuestionEditReq primaryReq = new DocumentSegmentQuestionEditReq();
        primaryReq.setDocUuid(qaDoc.getUuid());
        primaryReq.setContent(primaryQuestion);
        primaryReq.setAnswerContent(answerContent);

        DocumentSegmentQuestion savedPrimary = documentSegmentManageService.saveOrUpdateQuestion(qaDoc, kb, primaryReq);
        Long answerSegmentId = savedPrimary.getAnswerSegmentId();
        DocumentSegment answerSeg = documentSegmentService != null && answerSegmentId != null
                ? documentSegmentService.getById(answerSegmentId)
                : null;
        String answerSegUuid = answerSeg != null ? StringUtils.defaultString(answerSeg.getUuid()) : "";

        List<String> questionUuids = new ArrayList<>();
        questionUuids.add(savedPrimary.getUuid());

        // Attach optional similar phrasings to the same answer segment
        if (req.getExtraQuestions() != null && answerSegmentId != null) {
            Set<String> extraSet = new LinkedHashSet<>();
            for (String extra : req.getExtraQuestions()) {
                if (StringUtils.isNotBlank(extra) && !extra.trim().equalsIgnoreCase(primaryQuestion)) {
                    extraSet.add(extra.trim());
                }
            }
            for (String extraQ : extraSet) {
                DocumentSegmentQuestionEditReq extraReq = new DocumentSegmentQuestionEditReq();
                extraReq.setDocUuid(qaDoc.getUuid());
                extraReq.setAnswerSegmentId(answerSegmentId);
                extraReq.setContent(extraQ);
                try {
                    DocumentSegmentQuestion savedExtra = documentSegmentManageService.saveOrUpdateQuestion(qaDoc, kb, extraReq);
                    if (savedExtra != null && StringUtils.isNotBlank(savedExtra.getUuid())) {
                        questionUuids.add(savedExtra.getUuid());
                    }
                } catch (BaseException dupEx) {
                    log.debug("Skipped duplicate extra FAQ question '{}': {}", extraQ, dupEx.getMessage());
                }
            }
        }

        // Mark source message as promoted if provided
        if (StringUtils.isNotBlank(req.getSourceMessageUuid()) && csMessageMapper != null) {
            CsMessage srcMsg = csMessageMapper.selectOne(new LambdaQueryWrapper<CsMessage>()
                    .eq(CsMessage::getUuid, req.getSourceMessageUuid().trim())
                    .eq(CsMessage::getIsDeleted, false));
            if (srcMsg != null) {
                ObjectNode payload = srcMsg.getPayload() != null && srcMsg.getPayload().isObject()
                        ? (ObjectNode) srcMsg.getPayload().deepCopy()
                        : JsonUtil.createObjectNode();
                payload.put("promotedToFaq", true);
                payload.put("promotedKbUuid", kb.getUuid());
                payload.put("promotedDocUuid", qaDoc.getUuid());
                payload.put("promotedSegmentUuid", answerSegUuid);
                if (operator != null && StringUtils.isNotBlank(operator.getUuid())) {
                    payload.put("promotedByUserUuid", operator.getUuid());
                }
                srcMsg.setPayload(payload);
                csMessageMapper.updateById(srcMsg);
            }
        }

        return CsPromoteFaqResp.builder()
                .kbUuid(kb.getUuid())
                .kbTitle(kb.getTitle())
                .docUuid(qaDoc.getUuid())
                .docTitle(qaDoc.getTitle())
                .answerSegmentUuid(answerSegUuid)
                .questionUuids(questionUuids)
                .indexingTriggered(true)
                .message(String.format("已沉淀至知识库「%s」- 文档「%s」（含 %d 条问法）并已触发向量索引",
                        kb.getTitle(), qaDoc.getTitle(), questionUuids.size()))
                .build();
    }

    private KnowledgeBase resolveTargetKnowledgeBase(String requestedKbUuid) {
        if (StringUtils.isNotBlank(requestedKbUuid)) {
            return knowledgeBaseService.getOrThrow(requestedKbUuid.trim());
        }
        if (csBotService != null) {
            CsBot defaultBot = csBotService.getDefaultEnabledBot();
            if (defaultBot != null && defaultBot.getKbUuids() != null && defaultBot.getKbUuids().isArray()) {
                for (JsonNode n : defaultBot.getKbUuids()) {
                    if (n != null && !n.isNull() && StringUtils.isNotBlank(n.asText())) {
                        KnowledgeBase found = knowledgeBaseService.lambdaQuery()
                                .eq(KnowledgeBase::getUuid, n.asText().trim())
                                .eq(KnowledgeBase::getIsDeleted, false)
                                .one();
                        if (found != null) {
                            return found;
                        }
                    }
                }
            }
        }
        KnowledgeBase first = knowledgeBaseService.lambdaQuery()
                .eq(KnowledgeBase::getIsDeleted, false)
                .orderByAsc(KnowledgeBase::getId)
                .last("limit 1")
                .one();
        if (first == null) {
            throw new BaseException(ErrorEnum.A_DATA_NOT_FOUND.getCode(), "未找到可用知识库，请先在知识库管理中创建 FAQ 知识库");
        }
        return first;
    }

    private KbDocument resolveOrCreateQaDocument(KnowledgeBase kb, String requestedDocUuid) {
        if (StringUtils.isNotBlank(requestedDocUuid)) {
            KbDocument doc = kbDocumentService.getEnable(requestedDocUuid.trim());
            if (doc != null && kb.getUuid().equals(doc.getKbUuid())) {
                return doc;
            }
        }
        List<KbDocument> existingQaDocs = kbDocumentService.lambdaQuery()
                .eq(KbDocument::getKbUuid, kb.getUuid())
                .eq(KbDocument::getSegmentMode, SegmentModeEnum.QA)
                .eq(KbDocument::getIsEnabled, true)
                .eq(KbDocument::getIsDeleted, false)
                .orderByDesc(KbDocument::getId)
                .list();
        if (!existingQaDocs.isEmpty()) {
            // Prefer dedicated flywheel doc if already created, otherwise first QA doc
            return existingQaDocs.stream()
                    .filter(d -> DEFAULT_FLYWHEEL_DOC_TITLE.equals(d.getTitle()))
                    .findFirst()
                    .orElse(existingQaDocs.get(0));
        }

        KbDocument created = new KbDocument();
        created.setUuid(UuidUtil.createShort());
        created.setKbId(kb.getId());
        created.setKbUuid(kb.getUuid());
        created.setTitle(DEFAULT_FLYWHEEL_DOC_TITLE);
        created.setBrief("由客服会话质检复盘与人工坐席一键沉淀的标准 FAQ 问答对集合");
        created.setRemark("");
        created.setSegmentMode(SegmentModeEnum.QA);
        created.setEmbeddingStatus(EmbeddingStatusEnum.DONE);
        created.setGraphicalStatus(GraphicalStatusEnum.NONE);
        created.setEmbeddingHitCount(0);
        created.setGraphHitCount(0);
        created.setIsEnabled(true);
        created.setIndexVersion(0);
        kbDocumentService.save(created);
        return created;
    }

    private boolean isEvaluatedAiTextReply(CsMessage m) {
        if (m == null) {
            return false;
        }
        if (!CsSenderTypeEnum.AI.getValue().equals(m.getSenderType())) {
            return false;
        }
        if (!CsMessageTypeEnum.TEXT.getValue().equals(m.getMsgType())) {
            return false;
        }
        // Exclude initial greeting message (has welcome=true or empty tool/intent metadata on first welcome)
        if (m.getPayload() != null && m.getPayload().path("welcome").asBoolean(false)) {
            return false;
        }
        return StringUtils.isNotBlank(m.getContent());
    }

    private double extractConfidenceScore(CsMessage m, double fallbackKbScore) {
        if (m.getPayload() != null && m.getPayload().has("confidenceScore") && !m.getPayload().get("confidenceScore").isNull()) {
            return m.getPayload().path("confidenceScore").asDouble(fallbackKbScore);
        }
        return Boolean.TRUE.equals(m.getIsHitKb()) ? Math.max(fallbackKbScore, 0.7) : fallbackKbScore;
    }

    private String findNextAgentReply(List<CsMessage> sessionMsgs, int startIdx) {
        for (int j = startIdx; j < sessionMsgs.size(); j++) {
            CsMessage next = sessionMsgs.get(j);
            if (CsSenderTypeEnum.AGENT.getValue().equals(next.getSenderType())
                    && CsMessageTypeEnum.TEXT.getValue().equals(next.getMsgType())
                    && StringUtils.isNotBlank(next.getContent())) {
                return next.getContent().trim();
            }
        }
        return "";
    }

    public static String normalizeQuestionKey(String question) {
        if (StringUtils.isBlank(question)) {
            return "";
        }
        String cleaned = NORMALIZE_PATTERN.matcher(question.trim().toLowerCase(Locale.ROOT)).replaceAll("");
        return cleaned.length() > 64 ? cleaned.substring(0, 64) : cleaned;
    }

    private static final class QuestionCluster {
        final String key;
        final String representativeQuestion;
        int occurrenceCount;
        int dislikeCount;
        int missedCount;
        int lowConfidenceCount;
        double kbScoreSum;
        String sampleSessionUuid;
        String sampleCustomerMessageUuid;
        String sampleAiMessageUuid;
        String sampleAiReply;
        String sampleAgentReply;
        boolean alreadyPromoted;
        LocalDateTime lastSeenAt;

        QuestionCluster(String key, String representativeQuestion) {
            this.key = key;
            this.representativeQuestion = representativeQuestion;
        }
    }
}
