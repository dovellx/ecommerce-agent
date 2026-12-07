package com.moyz.adi.cs.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.moyz.adi.common.entity.LLMCallRecord;
import com.moyz.adi.common.service.LLMCallRecordService;
import com.moyz.adi.cs.dto.CsAnalyticsOverviewResp;
import com.moyz.adi.cs.entity.CsSession;
import com.moyz.adi.cs.entity.CsSessionTransferLog;
import com.moyz.adi.cs.entity.CsTicket;
import com.moyz.adi.cs.enums.CsSessionStatusEnum;
import com.moyz.adi.cs.enums.CsTicketCategoryEnum;
import com.moyz.adi.cs.enums.CsTicketStatusEnum;
import com.moyz.adi.cs.mapper.CsSessionMapper;
import com.moyz.adi.cs.mapper.CsSessionTransferLogMapper;
import com.moyz.adi.cs.mapper.CsTicketMapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 客服运营监控大盘聚合服务：
 * 结合 {@code cs_session}、{@code cs_session_transfer_log}、{@code cs_ticket} 与 {@code adi_llm_call_record}
 * 实时计算会话总量、AI 独立解决率、转人工率、FRT、AHT、CSAT 分布、工单 SLA 与单会话 Token 成本。
 */
@Slf4j
@Service
public class CsAnalyticsService {

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    // Blended RMB estimate per 1K tokens (¥0.002/1k input, ¥0.006/1k output)
    private static final double INPUT_PRICE_PER_1K = 0.002;
    private static final double OUTPUT_PRICE_PER_1K = 0.006;

    @Resource
    private CsSessionMapper csSessionMapper;

    @Resource
    private CsSessionTransferLogMapper transferLogMapper;

    @Resource
    private CsTicketMapper csTicketMapper;

    @Resource
    private LLMCallRecordService llmCallRecordService;

    public CsAnalyticsOverviewResp getOverview(Integer daysRaw) {
        int days = daysRaw == null ? 7 : Math.min(90, Math.max(1, daysRaw));
        LocalDate today = LocalDate.now();
        LocalDate startDate = today.minusDays(days - 1L);
        LocalDateTime since = startDate.atStartOfDay();

        List<CsSession> sessions = csSessionMapper.selectList(new LambdaQueryWrapper<CsSession>()
                .eq(CsSession::getIsDeleted, false)
                .ge(CsSession::getCreateTime, since));

        List<CsSessionTransferLog> transferLogs = transferLogMapper != null
                ? transferLogMapper.selectList(new LambdaQueryWrapper<CsSessionTransferLog>()
                .eq(CsSessionTransferLog::getIsDeleted, false)
                .ge(CsSessionTransferLog::getCreateTime, since))
                : List.of();

        Set<Long> handedOffSessionIds = new HashSet<>();
        for (CsSessionTransferLog logRow : transferLogs) {
            if (logRow.getSessionId() != null && logRow.getSessionId() > 0
                    && ("QUEUE".equalsIgnoreCase(logRow.getToType()) || "AGENT".equalsIgnoreCase(logRow.getToType()))) {
                handedOffSessionIds.add(logRow.getSessionId());
            }
        }

        List<CsTicket> tickets = csTicketMapper != null
                ? csTicketMapper.selectList(new LambdaQueryWrapper<CsTicket>()
                .eq(CsTicket::getIsDeleted, false)
                .ge(CsTicket::getCreateTime, since))
                : List.of();

        List<LLMCallRecord> llmRecords = llmCallRecordService != null
                ? llmCallRecordService.lambdaQuery()
                .eq(LLMCallRecord::getIsDeleted, false)
                .ge(LLMCallRecord::getRequestTime, since)
                .list()
                : List.of();

        // Prepare daily trend map
        Map<String, DailyAccumulator> dailyMap = new LinkedHashMap<>();
        for (int i = 0; i < days; i++) {
            String key = startDate.plusDays(i).format(DATE_FMT);
            dailyMap.put(key, new DailyAccumulator(key));
        }

        long totalSessions = sessions.size();
        long handoffSessions = 0;
        long aiResolvedSessions = 0;
        long activeSessions = 0;
        long closedSessions = 0;

        long frtSum = 0;
        long frtCount = 0;
        long ahtSecSum = 0;
        long ahtCount = 0;

        long csatSum = 0;
        long csatCount = 0;
        long csatPositiveCount = 0;
        Map<Integer, Long> csatBuckets = new LinkedHashMap<>();
        for (int s = 1; s <= 5; s++) {
            csatBuckets.put(s, 0L);
        }

        Map<String, Long> intentCounts = new HashMap<>();
        Map<String, Long> skillCounts = new HashMap<>();

        for (CsSession s : sessions) {
            boolean isHandoff = (s.getAssignedAgentId() != null && s.getAssignedAgentId() > 0)
                    || CsSessionStatusEnum.QUEUING.getValue().equals(s.getStatus())
                    || CsSessionStatusEnum.AGENT_SERVING.getValue().equals(s.getStatus())
                    || StringUtils.isNotBlank(s.getHandoffReason())
                    || (s.getId() != null && handedOffSessionIds.contains(s.getId()));
            if (isHandoff) {
                handoffSessions++;
            } else {
                aiResolvedSessions++;
            }
            if (CsSessionStatusEnum.CLOSED.getValue().equals(s.getStatus())) {
                closedSessions++;
            } else {
                activeSessions++;
            }

            if (s.getFirstResponseMs() != null && s.getFirstResponseMs() > 0) {
                frtSum += s.getFirstResponseMs();
                frtCount++;
            }
            if (s.getCreateTime() != null) {
                LocalDateTime endTime = s.getClosedAt() != null ? s.getClosedAt() : s.getLastMessageTime();
                if (endTime != null && !endTime.isBefore(s.getCreateTime())) {
                    ahtSecSum += Math.max(1L, Duration.between(s.getCreateTime(), endTime).getSeconds());
                    ahtCount++;
                }
            }
            if (s.getCsatScore() != null && s.getCsatScore() >= 1 && s.getCsatScore() <= 5) {
                csatSum += s.getCsatScore();
                csatCount++;
                if (s.getCsatScore() >= 4) {
                    csatPositiveCount++;
                }
                csatBuckets.merge(s.getCsatScore(), 1L, Long::sum);
            }

            String intent = StringUtils.defaultIfBlank(s.getIntentCategory(), "UNCLASSIFIED");
            intentCounts.merge(intent, 1L, Long::sum);

            String skill = StringUtils.defaultIfBlank(s.getSkillGroup(), "GENERAL");
            skillCounts.merge(skill, 1L, Long::sum);

            String dayKey = s.getCreateTime() != null ? s.getCreateTime().toLocalDate().format(DATE_FMT) : today.format(DATE_FMT);
            DailyAccumulator acc = dailyMap.get(dayKey);
            if (acc != null) {
                acc.totalSessions++;
                if (isHandoff) {
                    acc.handoffSessions++;
                } else {
                    acc.aiResolvedSessions++;
                }
                if (s.getFirstResponseMs() != null && s.getFirstResponseMs() > 0) {
                    acc.frtSum += s.getFirstResponseMs();
                    acc.frtCount++;
                }
            }
        }

        // Tickets metrics
        long totalTickets = tickets.size();
        long openTickets = 0;
        long resolvedTickets = 0;
        long slaBreachedTickets = 0;
        Map<String, Long> ticketCatCounts = new HashMap<>();
        LocalDateTime now = LocalDateTime.now();

        for (CsTicket t : tickets) {
            CsTicketStatusEnum st = CsTicketStatusEnum.fromValue(t.getStatus());
            if (st == CsTicketStatusEnum.RESOLVED || st == CsTicketStatusEnum.CLOSED) {
                resolvedTickets++;
            } else {
                openTickets++;
            }
            boolean breached = Boolean.TRUE.equals(t.getSlaBreached())
                    || (st != null && st.isActiveForSla() && t.getSlaDeadline() != null && now.isAfter(t.getSlaDeadline()));
            if (breached) {
                slaBreachedTickets++;
            }
            String cat = StringUtils.defaultIfBlank(t.getCategory(), "OTHER");
            ticketCatCounts.merge(cat, 1L, Long::sum);

            String dayKey = t.getCreateTime() != null ? t.getCreateTime().toLocalDate().format(DATE_FMT) : today.format(DATE_FMT);
            DailyAccumulator acc = dailyMap.get(dayKey);
            if (acc != null) {
                acc.ticketCreated++;
            }
        }

        // Token metrics from adi_llm_call_record
        long totalInputTokens = 0;
        long totalOutputTokens = 0;
        for (LLMCallRecord r : llmRecords) {
            long inTok = r.getInputTokens() != null ? Math.max(0, r.getInputTokens()) : 0;
            long outTok = r.getOutputTokens() != null ? Math.max(0, r.getOutputTokens()) : 0;
            totalInputTokens += inTok;
            totalOutputTokens += outTok;

            if (r.getRequestTime() != null) {
                String dayKey = r.getRequestTime().toLocalDate().format(DATE_FMT);
                DailyAccumulator acc = dailyMap.get(dayKey);
                if (acc != null) {
                    acc.totalTokens += (inTok + outTok);
                }
            }
        }
        long totalTokens = totalInputTokens + totalOutputTokens;
        long avgTokensPerSession = totalSessions > 0 ? Math.round((double) totalTokens / totalSessions) : 0L;
        double estimatedCost = round4((totalInputTokens / 1000.0) * INPUT_PRICE_PER_1K + (totalOutputTokens / 1000.0) * OUTPUT_PRICE_PER_1K);
        double costPerSession = totalSessions > 0 ? round4(estimatedCost / totalSessions) : 0.0;

        List<CsAnalyticsOverviewResp.CsatBucket> csatList = new ArrayList<>();
        for (int score = 1; score <= 5; score++) {
            csatList.add(CsAnalyticsOverviewResp.CsatBucket.builder()
                    .score(score)
                    .count(csatBuckets.getOrDefault(score, 0L))
                    .build());
        }

        List<CsAnalyticsOverviewResp.DailyTrendItem> dailyTrends = dailyMap.values().stream()
                .map(a -> CsAnalyticsOverviewResp.DailyTrendItem.builder()
                        .date(a.date)
                        .totalSessions(a.totalSessions)
                        .aiResolvedSessions(a.aiResolvedSessions)
                        .handoffSessions(a.handoffSessions)
                        .ticketCreated(a.ticketCreated)
                        .avgFrtMs(a.frtCount > 0 ? Math.round((double) a.frtSum / a.frtCount) : 0L)
                        .totalTokens(a.totalTokens)
                        .build())
                .toList();

        return CsAnalyticsOverviewResp.builder()
                .days(days)
                .totalSessions(totalSessions)
                .aiResolvedSessions(aiResolvedSessions)
                .aiResolutionRate(percent(aiResolvedSessions, totalSessions))
                .handoffSessions(handoffSessions)
                .handoffRate(percent(handoffSessions, totalSessions))
                .activeSessions(activeSessions)
                .closedSessions(closedSessions)
                .avgFirstResponseMs(frtCount > 0 ? Math.round((double) frtSum / frtCount) : 0L)
                .avgHandleTimeSeconds(ahtCount > 0 ? Math.round((double) ahtSecSum / ahtCount) : 0L)
                .csatAvgScore(csatCount > 0 ? round2((double) csatSum / csatCount) : 0.0)
                .csatTotalCount(csatCount)
                .csatPositiveRate(percent(csatPositiveCount, csatCount))
                .csatDistribution(csatList)
                .totalTickets(totalTickets)
                .openTickets(openTickets)
                .resolvedTickets(resolvedTickets)
                .slaBreachedTickets(slaBreachedTickets)
                .ticketResolutionRate(percent(resolvedTickets, totalTickets))
                .ticketSlaComplianceRate(totalTickets > 0 ? percent(totalTickets - slaBreachedTickets, totalTickets) : 100.0)
                .totalInputTokens(totalInputTokens)
                .totalOutputTokens(totalOutputTokens)
                .totalTokens(totalTokens)
                .avgTokensPerSession(avgTokensPerSession)
                .estimatedTokenCostYuan(estimatedCost)
                .costPerSessionYuan(costPerSession)
                .dailyTrends(dailyTrends)
                .intentDistribution(toNameValueList(intentCounts, this::intentLabel))
                .ticketCategoryDistribution(toNameValueList(ticketCatCounts, this::ticketCategoryLabel))
                .skillGroupDistribution(toNameValueList(skillCounts, this::skillGroupLabel))
                .build();
    }

    private List<CsAnalyticsOverviewResp.NameValueItem> toNameValueList(Map<String, Long> map,
                                                                        java.util.function.Function<String, String> labelFn) {
        return map.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue(Comparator.reverseOrder()))
                .map(e -> CsAnalyticsOverviewResp.NameValueItem.builder()
                        .name(e.getKey())
                        .label(labelFn.apply(e.getKey()))
                        .value(e.getValue())
                        .build())
                .toList();
    }

    private String intentLabel(String code) {
        return switch (StringUtils.defaultString(code).toUpperCase()) {
            case "PRE_SALE" -> "售前导购";
            case "IN_SALE" -> "售中查单/物流";
            case "AFTER_SALE" -> "售后退换/维权";
            case "POLICY_FAQ" -> "规则政策问答";
            case "CHITCHAT_OTHER" -> "日常寒暄/其他";
            case "HANDOFF" -> "强转人工";
            case "GUARDRAIL_BLOCKED" -> "护栏拦截";
            default -> "未分类";
        };
    }

    private String ticketCategoryLabel(String code) {
        CsTicketCategoryEnum cat = CsTicketCategoryEnum.fromValueOrDefault(code, CsTicketCategoryEnum.OTHER);
        return cat.getLabel();
    }

    private String skillGroupLabel(String code) {
        return switch (StringUtils.defaultString(code).toUpperCase()) {
            case "PRE_SALE" -> "售前导购组";
            case "AFTER_SALE" -> "售后维权组";
            case "VIP" -> "VIP 专属组";
            default -> "综合客服组";
        };
    }

    private double percent(long numerator, long denominator) {
        if (denominator <= 0) {
            return 0.0;
        }
        return round2((numerator * 100.0) / denominator);
    }

    private double round2(double v) {
        return BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    private double round4(double v) {
        return BigDecimal.valueOf(v).setScale(4, RoundingMode.HALF_UP).doubleValue();
    }

    private static final class DailyAccumulator {
        final String date;
        long totalSessions;
        long aiResolvedSessions;
        long handoffSessions;
        long ticketCreated;
        long frtSum;
        long frtCount;
        long totalTokens;

        DailyAccumulator(String date) {
            this.date = date;
        }
    }
}
