package com.moyz.adi.cs.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.moyz.adi.common.cosntant.RedisKeyConstant;
import com.moyz.adi.common.entity.User;
import com.moyz.adi.common.enums.ErrorEnum;
import com.moyz.adi.common.enums.UserRoleEnum;
import com.moyz.adi.common.exception.BaseException;
import com.moyz.adi.common.memory.shortterm.RedisChatMemoryStore;
import com.moyz.adi.common.util.JsonUtil;
import com.moyz.adi.common.util.UuidUtil;
import com.moyz.adi.cs.card.CsCardPayloadBuilder;
import com.moyz.adi.cs.dto.CsAgentSessionItemResp;
import com.moyz.adi.cs.dto.CsAgentTransferReq;
import com.moyz.adi.cs.dto.CsMessageResp;
import com.moyz.adi.cs.dto.CsQueueStatusResp;
import com.moyz.adi.cs.entity.CsAgentProfile;
import com.moyz.adi.cs.entity.CsCustomer;
import com.moyz.adi.cs.entity.CsMessage;
import com.moyz.adi.cs.entity.CsSession;
import com.moyz.adi.cs.entity.CsSessionTransferLog;
import com.moyz.adi.cs.enums.CsAgentWorkStatusEnum;
import com.moyz.adi.cs.enums.CsMessageFeedbackEnum;
import com.moyz.adi.cs.enums.CsMessageTypeEnum;
import com.moyz.adi.cs.enums.CsSenderTypeEnum;
import com.moyz.adi.cs.enums.CsSessionStatusEnum;
import com.moyz.adi.cs.enums.CsSkillGroupEnum;
import com.moyz.adi.cs.enums.CsVipLevelEnum;
import com.moyz.adi.cs.mapper.CsMessageMapper;
import com.moyz.adi.cs.mapper.CsSessionMapper;
import com.moyz.adi.cs.mapper.CsSessionTransferLogMapper;
import com.moyz.adi.cs.ws.CsWsEventType;
import com.moyz.adi.cs.ws.CsWsFrame;
import com.moyz.adi.cs.ws.CsWsRedisBroadcaster;
import dev.langchain4j.data.message.AiMessage;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.text.MessageFormat;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 转人工排队与智能坐席路由引擎：
 * <ul>
 *   <li>Redis SortedSet 按技能组分队列（{@code cs:queue:{skillGroup}}），VIP 买家自动优先加权；</li>
 *   <li>自动路由策略：在线（{@code ONLINE}）+ 未满载（{@code currentLoad < maxConcurrent}）+ 技能组匹配 + 熟客优先 + 最少负载；</li>
 *   <li>支持手动抢单、坐席间转接（转指定坐席或转技能组队列）、释放回 AI、取消排队与结束会话（自动下发 CSAT 评价卡）。</li>
 * </ul>
 */
@Slf4j
@Service
public class CsHandoffQueueService {

    private static final List<String> SKILL_PRIORITY_ORDER = List.of(
            CsSkillGroupEnum.VIP.getValue(),
            CsSkillGroupEnum.AFTER_SALE.getValue(),
            CsSkillGroupEnum.PRE_SALE.getValue(),
            CsSkillGroupEnum.GENERAL.getValue()
    );

    private static final long VIP_BOOST_MS = 3_600_000L;
    private static final long GOLD_BOOST_MS = 1_200_000L;
    private static final long SILVER_BOOST_MS = 300_000L;
    private static final int ESTIMATED_SECONDS_PER_SLOT = 45;

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Resource
    private CsSessionMapper csSessionMapper;

    @Resource
    private CsMessageMapper csMessageMapper;

    @Resource
    private CsSessionTransferLogMapper transferLogMapper;

    @Resource
    private CsCustomerService csCustomerService;

    @Resource
    private CsAgentProfileService csAgentProfileService;

    @Resource
    private CsMessageService csMessageService;

    @Resource
    private CsCopilotService csCopilotService;

    @Resource
    private CsWsRedisBroadcaster wsBroadcaster;

    @Resource
    private RedisChatMemoryStore redisChatMemoryStore;

    public static String buildQueueRedisKey(String skillGroup) {
        String sg = normalizeSkillGroup(skillGroup);
        return MessageFormat.format(RedisKeyConstant.CS_QUEUE, sg);
    }

    /**
     * 计算 SortedSet 排队优先级分值（分值越小越靠前，VIP 自动加权插队）。
     */
    public static double computeQueueScore(long nowMillis, String vipLevel) {
        long boost = 0L;
        if (CsVipLevelEnum.VIP.getValue().equalsIgnoreCase(vipLevel)) {
            boost = VIP_BOOST_MS;
        } else if (CsVipLevelEnum.GOLD.getValue().equalsIgnoreCase(vipLevel)) {
            boost = GOLD_BOOST_MS;
        } else if (CsVipLevelEnum.SILVER.getValue().equalsIgnoreCase(vipLevel)) {
            boost = SILVER_BOOST_MS;
        }
        return (double) (nowMillis - boost);
    }

    public static String normalizeSkillGroup(String raw) {
        CsSkillGroupEnum parsed = CsSkillGroupEnum.fromValue(raw);
        return parsed != null ? parsed.getValue() : CsSkillGroupEnum.GENERAL.getValue();
    }

    /**
     * 买家请求转人工或由 AI L1/L4 触发转人工：先尝试自动路由在线坐席，若无空闲坐席则入 Redis 技能组队列。
     */
    @Transactional(rollbackFor = Exception.class)
    public CsQueueStatusResp requestHandoff(CsSession session, String requestedSkillGroup, String reason) {
        if (session == null) {
            throw new BaseException(ErrorEnum.A_DATA_NOT_FOUND.getCode(), "会话不存在");
        }
        if (CsSessionStatusEnum.CLOSED.getValue().equals(session.getStatus())) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "当前会话已结束，无法转接人工");
        }
        if (CsSessionStatusEnum.AGENT_SERVING.getValue().equals(session.getStatus())) {
            CsAgentProfile currentAgent = csAgentProfileService.findByUserId(session.getAssignedAgentId());
            return CsQueueStatusResp.builder()
                    .sessionUuid(session.getUuid())
                    .status(session.getStatus())
                    .skillGroup(session.getSkillGroup())
                    .position(0)
                    .queueLength(0)
                    .estimatedWaitSeconds(0)
                    .assignedAgentUuid(session.getAssignedAgentUuid())
                    .assignedAgentName(currentAgent != null ? currentAgent.getDisplayName() : "人工客服")
                    .onlineAgentCount(csAgentProfileService.countOnlineAgents())
                    .suggestTicket(false)
                    .reason(session.getHandoffReason())
                    .build();
        }

        CsCustomer customer = csCustomerService != null && StringUtils.isNotBlank(session.getCustomerUuid())
                ? csCustomerService.findActiveByUuid(session.getCustomerUuid())
                : null;
        String vipLevel = customer != null ? customer.getVipLevel() : CsVipLevelEnum.NORMAL.getValue();
        String effectiveSkillGroup = resolveEffectiveSkillGroup(requestedSkillGroup, session.getSkillGroup(), vipLevel);
        String safeReason = StringUtils.defaultIfBlank(reason,
                StringUtils.defaultIfBlank(session.getHandoffReason(), "EXPLICIT_REQUEST"));

        session.setSkillGroup(effectiveSkillGroup);
        session.setHandoffReason(safeReason);

        // Try auto-routing to an eligible online agent first
        CsAgentProfile matchedAgent = selectBestAgent(session.getCustomerId(), effectiveSkillGroup);
        if (matchedAgent != null) {
            return assignSessionToAgent(session, matchedAgent, "AI", 0L, "", "AUTO_ROUTE", safeReason);
        }

        // No available agent -> enter Redis SortedSet queue
        session.setStatus(CsSessionStatusEnum.QUEUING.getValue());
        session.setLastMessageTime(LocalDateTime.now());
        csSessionMapper.updateById(session);

        removeFromAllQueues(session.getUuid());
        String queueKey = buildQueueRedisKey(effectiveSkillGroup);
        double score = computeQueueScore(System.currentTimeMillis(), vipLevel);
        enqueueRedis(queueKey, session.getUuid(), score);

        recordTransferLog(session, "AI", 0L, "", "QUEUE", 0L, "", effectiveSkillGroup, safeReason);

        CsQueueStatusResp queueStatus = buildQueueStatus(session, effectiveSkillGroup, safeReason);
        pushQueuePositionToCustomer(session, queueStatus);
        broadcastQueueUpdated(effectiveSkillGroup, session.getUuid(), "ENQUEUED", queueStatus.getQueueLength());
        return queueStatus;
    }

    /**
     * 坐席上线或释放槽位时，自动从其所属技能组队列拉取最高优先级等待会话。
     */
    @Transactional(rollbackFor = Exception.class)
    public List<CsQueueStatusResp> tryAutoDispatchForAgent(CsAgentProfile agent) {
        List<CsQueueStatusResp> dispatched = new ArrayList<>();
        if (agent == null || !CsAgentWorkStatusEnum.ONLINE.getValue().equals(agent.getWorkStatus())) {
            return dispatched;
        }
        int max = agent.getMaxConcurrent() != null ? agent.getMaxConcurrent() : CsAgentProfileService.DEFAULT_MAX_CONCURRENT;
        int load = agent.getCurrentLoad() != null ? agent.getCurrentLoad() : 0;
        if (load >= max) {
            return dispatched;
        }

        List<String> agentSkills = csAgentProfileService.extractSkillGroups(agent);
        List<String> scanOrder = new ArrayList<>();
        for (String sg : SKILL_PRIORITY_ORDER) {
            if (agentSkills.isEmpty() || agentSkills.contains(sg) || CsSkillGroupEnum.GENERAL.getValue().equals(sg)) {
                scanOrder.add(sg);
            }
        }

        while (load < max) {
            CsSession nextSession = popNextWaitingSession(scanOrder);
            if (nextSession == null) {
                break;
            }
            CsQueueStatusResp assigned = assignSessionToAgent(
                    nextSession, agent, "QUEUE", 0L, "", "AUTO_ROUTE",
                    StringUtils.defaultIfBlank(nextSession.getHandoffReason(), "QUEUE_AUTO_DISPATCH"));
            dispatched.add(assigned);
            load++;
        }
        return dispatched;
    }

    /**
     * 人工坐席从排队池手动抢单接管会话。
     */
    @Transactional(rollbackFor = Exception.class)
    public CsQueueStatusResp claimQueuedSession(User agentUser, String sessionUuid) {
        CsAgentProfile agent = csAgentProfileService.getOrCreateProfile(agentUser);
        int max = agent.getMaxConcurrent() != null ? agent.getMaxConcurrent() : CsAgentProfileService.DEFAULT_MAX_CONCURRENT;
        int load = agent.getCurrentLoad() != null ? agent.getCurrentLoad() : 0;
        if (load >= max) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "当前接待并发已满（" + load + "/" + max + "），请先结束或转接现有会话");
        }
        CsSession session = requireActiveSessionByUuid(sessionUuid);
        if (!CsSessionStatusEnum.QUEUING.getValue().equals(session.getStatus())) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "该会话已被其他坐席接管或已退出排队（当前状态：" + session.getStatus() + "）");
        }
        return assignSessionToAgent(session, agent, "QUEUE", 0L, "", "MANUAL_CLAIM", "坐席手动抢单接管");
    }

    /**
     * 坐席间转接（可转给指定坐席，也可转入目标技能组排队重新分配）。
     */
    @Transactional(rollbackFor = Exception.class)
    public CsQueueStatusResp transferSession(User fromAgentUser, String sessionUuid, CsAgentTransferReq req) {
        CsSession session = requireActiveSessionByUuid(sessionUuid);
        if (!CsSessionStatusEnum.AGENT_SERVING.getValue().equals(session.getStatus())) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "仅人工接待中的会话支持转接");
        }
        if (!fromAgentUser.hasAnyRole(UserRoleEnum.ADMIN) && !Objects.equals(session.getAssignedAgentId(), fromAgentUser.getId())) {
            throw new BaseException(ErrorEnum.A_USER_NOT_AUTH.getCode(), "仅当前接待坐席或管理员可转接该会话");
        }
        String reason = req != null && StringUtils.isNotBlank(req.getReason())
                ? req.getReason().trim()
                : "坐席内部协作转接";
        Long oldAgentId = session.getAssignedAgentId();
        String oldAgentUuid = session.getAssignedAgentUuid();

        // Option A: Transfer to specific target agent
        if (req != null && StringUtils.isNotBlank(req.getTargetAgentUuid())) {
            CsAgentProfile target = csAgentProfileService.findByProfileUuidOrUserUuid(req.getTargetAgentUuid());
            if (target == null) {
                throw new BaseException(ErrorEnum.A_DATA_NOT_FOUND.getCode(), "目标坐席不存在: " + req.getTargetAgentUuid());
            }
            if (Objects.equals(target.getUserId(), oldAgentId)) {
                throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "不能转接给当前已接待的同一坐席");
            }
            if (oldAgentId != null && oldAgentId > 0) {
                csAgentProfileService.decrementLoad(oldAgentId);
            }
            if (StringUtils.isNotBlank(req.getTargetSkillGroup())) {
                session.setSkillGroup(normalizeSkillGroup(req.getTargetSkillGroup()));
            }
            CsQueueStatusResp resp = assignSessionToAgent(
                    session, target, "AGENT", oldAgentId, oldAgentUuid, "AGENT_TRANSFER", reason);
            if (StringUtils.isNotBlank(oldAgentUuid) && wsBroadcaster != null) {
                wsBroadcaster.sendToAgent(oldAgentUuid, CsWsFrame.of(
                        CsWsEventType.SESSION_ASSIGNED, session.getUuid(), Map.of(
                                "sessionUuid", session.getUuid(),
                                "status", CsSessionStatusEnum.AGENT_SERVING.getValue(),
                                "transferredOut", true,
                                "agentUuid", target.getUserUuid(),
                                "agentName", target.getDisplayName()
                        )));
            }
            return resp;
        }

        // Option B: Transfer to target skill group queue
        String targetSkill = normalizeSkillGroup(req != null ? req.getTargetSkillGroup() : null);
        if (oldAgentId != null && oldAgentId > 0) {
            csAgentProfileService.decrementLoad(oldAgentId);
        }
        session.setAssignedAgentId(0L);
        session.setAssignedAgentUuid("");
        session.setSkillGroup(targetSkill);
        session.setStatus(CsSessionStatusEnum.QUEUING.getValue());
        session.setHandoffReason(reason);
        csSessionMapper.updateById(session);

        CsCustomer customer = csCustomerService != null ? csCustomerService.findActiveByUuid(session.getCustomerUuid()) : null;
        String vipLevel = customer != null ? customer.getVipLevel() : CsVipLevelEnum.NORMAL.getValue();

        CsAgentProfile matched = selectBestAgentExcluding(session.getCustomerId(), targetSkill, oldAgentId);
        if (matched != null) {
            return assignSessionToAgent(session, matched, "AGENT", oldAgentId, oldAgentUuid, "AGENT_TRANSFER", reason);
        }

        enqueueRedis(buildQueueRedisKey(targetSkill), session.getUuid(), computeQueueScore(System.currentTimeMillis(), vipLevel));
        recordTransferLog(session, "AGENT", oldAgentId, oldAgentUuid, "QUEUE", 0L, "", targetSkill, reason);
        CsMessageResp sysMsg = persistSystemNotice(session, "SESSION_TRANSFERRED_TO_QUEUE",
                "坐席已为您转接至「" + targetSkill + "」专席排队，请稍候。", reason, targetSkill);

        CsQueueStatusResp queueStatus = buildQueueStatus(session, targetSkill, reason);
        pushQueuePositionToCustomer(session, queueStatus);
        pushMessageToCustomer(session, sysMsg);
        broadcastQueueUpdated(targetSkill, session.getUuid(), "ENQUEUED", queueStatus.getQueueLength());
        return queueStatus;
    }

    /**
     * 坐席将人工会话释放回 AI 托管（人工坐席历史消息已同步写入 RedisChatMemoryStore，上下文无缝衔接）。
     */
    @Transactional(rollbackFor = Exception.class)
    public CsSession releaseToAi(User agentUser, String sessionUuid, String reason) {
        CsSession session = requireActiveSessionByUuid(sessionUuid);
        if (!CsSessionStatusEnum.AGENT_SERVING.getValue().equals(session.getStatus())) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "当前会话不在人工接待状态");
        }
        if (!agentUser.hasAnyRole(UserRoleEnum.ADMIN) && !Objects.equals(session.getAssignedAgentId(), agentUser.getId())) {
            throw new BaseException(ErrorEnum.A_USER_NOT_AUTH.getCode(), "仅当前接待坐席或管理员可释放会话回 AI");
        }
        Long oldAgentId = session.getAssignedAgentId();
        String oldAgentUuid = session.getAssignedAgentUuid();
        String safeReason = StringUtils.defaultIfBlank(reason, "人工坐席处理完毕，释放回 AI 智能客服继续服务");

        session.setStatus(CsSessionStatusEnum.AI_SERVING.getValue());
        session.setAssignedAgentId(0L);
        session.setAssignedAgentUuid("");
        session.setLastMessageTime(LocalDateTime.now());
        csSessionMapper.updateById(session);

        if (oldAgentId != null && oldAgentId > 0) {
            csAgentProfileService.decrementLoad(oldAgentId);
        }
        recordTransferLog(session, "AGENT", oldAgentId, oldAgentUuid, "AI", 0L, "", session.getSkillGroup(), safeReason);

        CsMessageResp sysMsg = persistSystemNotice(session, "SESSION_RELEASED_TO_AI",
                "人工客服已将本次会话交回智能客服「小智」继续为您服务，之前的沟通记录已完整同步。", safeReason, session.getSkillGroup());
        if (redisChatMemoryStore != null) {
            try {
                redisChatMemoryStore.appendMessage(session.getUuid(),
                        AiMessage.from("[系统交接] 人工客服已结束人工接待并将对话交回 AI 继续跟进。原因：" + safeReason));
            } catch (Exception e) {
                log.debug("Failed to append release notice to RedisChatMemoryStore: {}", e.getMessage());
            }
        }

        Map<String, Object> frameData = new LinkedHashMap<>();
        frameData.put("sessionUuid", session.getUuid());
        frameData.put("status", CsSessionStatusEnum.AI_SERVING.getValue());
        frameData.put("reason", safeReason);
        frameData.put("systemMessage", sysMsg);

        if (wsBroadcaster != null) {
            wsBroadcaster.sendToCustomer(session.getCustomerUuid(),
                    CsWsFrame.of(CsWsEventType.SESSION_RELEASED, session.getUuid(), frameData));
            pushMessageToCustomer(session, sysMsg);
            if (StringUtils.isNotBlank(oldAgentUuid)) {
                wsBroadcaster.sendToAgent(oldAgentUuid,
                        CsWsFrame.of(CsWsEventType.SESSION_RELEASED, session.getUuid(), frameData));
            }
        }

        // Auto-dispatch next waiting customer to the freed agent slot
        if (oldAgentId != null && oldAgentId > 0) {
            CsAgentProfile freed = csAgentProfileService.findByUserId(oldAgentId);
            if (freed != null) {
                tryAutoDispatchForAgent(freed);
            }
        }
        return session;
    }

    /**
     * 买家取消排队，返回 AI 接待。
     */
    @Transactional(rollbackFor = Exception.class)
    public CsSession cancelQueueForCustomer(CsSession session) {
        if (session == null) {
            throw new BaseException(ErrorEnum.A_DATA_NOT_FOUND.getCode(), "会话不存在");
        }
        if (!CsSessionStatusEnum.QUEUING.getValue().equals(session.getStatus())) {
            return session;
        }
        String skillGroup = normalizeSkillGroup(session.getSkillGroup());
        removeFromAllQueues(session.getUuid());
        session.setStatus(CsSessionStatusEnum.AI_SERVING.getValue());
        session.setLastMessageTime(LocalDateTime.now());
        csSessionMapper.updateById(session);

        recordTransferLog(session, "QUEUE", 0L, "", "AI", 0L, "", skillGroup, "买家主动取消排队");
        CsMessageResp sysMsg = persistSystemNotice(session, "QUEUE_CANCELLED",
                "您已取消人工排队，智能客服「小智」继续为您服务。", "CUSTOMER_CANCELLED_QUEUE", skillGroup);
        pushMessageToCustomer(session, sysMsg);
        broadcastQueueUpdated(skillGroup, session.getUuid(), "CANCELLED", getQueueLength(skillGroup));
        return session;
    }

    /**
     * 关闭会话（买家或坐席触发）：清理排队/释放坐席负载，持久化 CSAT 评价卡片，推送 {@code SESSION_CLOSED}。
     */
    @Transactional(rollbackFor = Exception.class)
    public CsSession closeSession(CsSession session, String closedBy, Long operatorAgentUserId) {
        if (session == null) {
            throw new BaseException(ErrorEnum.A_DATA_NOT_FOUND.getCode(), "会话不存在");
        }
        if (CsSessionStatusEnum.CLOSED.getValue().equals(session.getStatus())) {
            return session;
        }

        String prevStatus = session.getStatus();
        Long prevAgentId = session.getAssignedAgentId();
        String prevAgentUuid = session.getAssignedAgentUuid();
        String skillGroup = normalizeSkillGroup(session.getSkillGroup());

        if (CsSessionStatusEnum.QUEUING.getValue().equals(prevStatus)) {
            removeFromAllQueues(session.getUuid());
            broadcastQueueUpdated(skillGroup, session.getUuid(), "CLOSED", getQueueLength(skillGroup));
        }

        session.setStatus(CsSessionStatusEnum.CLOSED.getValue());
        session.setClosedAt(LocalDateTime.now());
        session.setLastMessageTime(LocalDateTime.now());
        csSessionMapper.updateById(session);

        if (CsSessionStatusEnum.AGENT_SERVING.getValue().equals(prevStatus) && prevAgentId != null && prevAgentId > 0) {
            csAgentProfileService.decrementLoad(prevAgentId);
        }

        ObjectNode csatPayload = CsCardPayloadBuilder.buildCsatCard(
                session.getUuid(),
                "本次服务已结束，请为我们的服务打分",
                "您的 1~5 星评价将帮助我们不断提升电商服务品质",
                session.getCsatScore() != null,
                session.getCsatScore(),
                session.getCsatComment()
        );
        CsMessage csatMsg = new CsMessage();
        csatMsg.setUuid(UuidUtil.createShort());
        csatMsg.setSessionId(session.getId());
        csatMsg.setSessionUuid(session.getUuid());
        csatMsg.setSenderType(CsSenderTypeEnum.SYSTEM.getValue());
        csatMsg.setSenderId(0L);
        csatMsg.setSenderUuid("");
        csatMsg.setMsgType(CsMessageTypeEnum.CARD_CSAT.getValue());
        csatMsg.setContent("本次会话已结束，欢迎您对服务进行满意度评价（1~5星）。");
        csatMsg.setPayload(csatPayload);
        csatMsg.setRefSources(JsonUtil.createArrayNode());
        csatMsg.setToolCalls(JsonUtil.createArrayNode());
        csatMsg.setFeedback(CsMessageFeedbackEnum.NONE.getValue());
        csatMsg.setIsHitKb(false);
        csatMsg.setKbTopScore(BigDecimal.ZERO);
        csMessageMapper.insert(csatMsg);
        CsMessageResp csatResp = csMessageService.toResp(csatMsg);

        Map<String, Object> closeData = new LinkedHashMap<>();
        closeData.put("sessionUuid", session.getUuid());
        closeData.put("status", CsSessionStatusEnum.CLOSED.getValue());
        closeData.put("closedBy", StringUtils.defaultIfBlank(closedBy, "SYSTEM"));
        closeData.put("csatCard", csatPayload);
        closeData.put("systemMessage", csatResp);

        if (wsBroadcaster != null) {
            wsBroadcaster.sendToCustomer(session.getCustomerUuid(),
                    CsWsFrame.of(CsWsEventType.SESSION_CLOSED, session.getUuid(), closeData));
            pushMessageToCustomer(session, csatResp);
            if (StringUtils.isNotBlank(prevAgentUuid)) {
                wsBroadcaster.sendToAgent(prevAgentUuid,
                        CsWsFrame.of(CsWsEventType.SESSION_CLOSED, session.getUuid(), closeData));
            }
        }

        if (CsSessionStatusEnum.AGENT_SERVING.getValue().equals(prevStatus) && prevAgentId != null && prevAgentId > 0) {
            CsAgentProfile freed = csAgentProfileService.findByUserId(prevAgentId);
            if (freed != null) {
                tryAutoDispatchForAgent(freed);
            }
        }
        return session;
    }

    public CsQueueStatusResp getQueueStatus(CsSession session) {
        if (session == null) {
            throw new BaseException(ErrorEnum.A_DATA_NOT_FOUND.getCode(), "会话不存在");
        }
        String skillGroup = normalizeSkillGroup(session.getSkillGroup());
        if (CsSessionStatusEnum.AGENT_SERVING.getValue().equals(session.getStatus())) {
            CsAgentProfile agent = csAgentProfileService.findByUserId(session.getAssignedAgentId());
            return CsQueueStatusResp.builder()
                    .sessionUuid(session.getUuid())
                    .status(session.getStatus())
                    .skillGroup(skillGroup)
                    .position(0)
                    .queueLength(0)
                    .estimatedWaitSeconds(0)
                    .assignedAgentUuid(session.getAssignedAgentUuid())
                    .assignedAgentName(agent != null ? agent.getDisplayName() : "人工客服")
                    .onlineAgentCount(csAgentProfileService.countOnlineAgents())
                    .suggestTicket(false)
                    .reason(session.getHandoffReason())
                    .build();
        }
        return buildQueueStatus(session, skillGroup, session.getHandoffReason());
    }

    /**
     * 坐席工作台左栏：查询当前坐席接待中会话列表（ADMIN 可选查看全部人工接待中会话）。
     */
    public List<CsAgentSessionItemResp> listActiveSessionsForAgent(User user, boolean includeAllForAdmin) {
        LambdaQueryWrapper<CsSession> wrapper = new LambdaQueryWrapper<CsSession>()
                .eq(CsSession::getStatus, CsSessionStatusEnum.AGENT_SERVING.getValue())
                .eq(CsSession::getIsDeleted, false)
                .orderByDesc(CsSession::getLastMessageTime)
                .orderByDesc(CsSession::getId);
        if (!includeAllForAdmin || !user.hasAnyRole(UserRoleEnum.ADMIN)) {
            wrapper.eq(CsSession::getAssignedAgentId, user.getId());
        }
        List<CsSession> sessions = csSessionMapper.selectList(wrapper);
        return enrichSessionItems(sessions, false);
    }

    /**
     * 坐席工作台左栏：查询排队池列表（按 VIP 加权 + 等待时长排序）。
     */
    public List<CsAgentSessionItemResp> listQueuedSessions(String skillGroupFilter) {
        LambdaQueryWrapper<CsSession> wrapper = new LambdaQueryWrapper<CsSession>()
                .eq(CsSession::getStatus, CsSessionStatusEnum.QUEUING.getValue())
                .eq(CsSession::getIsDeleted, false)
                .orderByAsc(CsSession::getUpdateTime);
        if (StringUtils.isNotBlank(skillGroupFilter)) {
            CsSkillGroupEnum sg = CsSkillGroupEnum.fromValue(skillGroupFilter);
            if (sg != null) {
                wrapper.eq(CsSession::getSkillGroup, sg.getValue());
            }
        }
        List<CsSession> sessions = csSessionMapper.selectList(wrapper);
        List<CsAgentSessionItemResp> items = enrichSessionItems(sessions, true);
        items.sort(Comparator
                .comparingInt((CsAgentSessionItemResp i) -> vipWeight(i.getVipLevel())).reversed()
                .thenComparing(Comparator.comparingLong(CsAgentSessionItemResp::getWaitingSeconds).reversed()));
        for (int idx = 0; idx < items.size(); idx++) {
            items.get(idx).setQueuePosition(idx + 1);
        }
        return items;
    }

    /**
     * 路由选择最佳坐席：在线 + 未满载 + 技能组匹配（回退 GENERAL）+ 熟客优先 + 最少负载。
     */
    public CsAgentProfile selectBestAgent(Long customerId, String skillGroup) {
        return selectBestAgentExcluding(customerId, skillGroup, null);
    }

    public CsAgentProfile selectBestAgentExcluding(Long customerId, String skillGroup, Long excludeAgentUserId) {
        List<CsAgentProfile> available = csAgentProfileService.listAvailableOnlineAgents();
        if (available.isEmpty()) {
            return null;
        }
        List<CsAgentProfile> candidates = available.stream()
                .filter(a -> excludeAgentUserId == null || !excludeAgentUserId.equals(a.getUserId()))
                .filter(a -> csAgentProfileService.supportsSkillGroup(a, skillGroup))
                .toList();
        if (candidates.isEmpty() && !CsSkillGroupEnum.GENERAL.getValue().equalsIgnoreCase(skillGroup)) {
            // Fallback to GENERAL skill group online agents
            candidates = available.stream()
                    .filter(a -> excludeAgentUserId == null || !excludeAgentUserId.equals(a.getUserId()))
                    .filter(a -> csAgentProfileService.supportsSkillGroup(a, CsSkillGroupEnum.GENERAL.getValue()))
                    .toList();
        }
        if (candidates.isEmpty()) {
            return null;
        }

        // Familiar agent priority (熟客优先)
        Long familiarAgentId = findLastServingAgentId(customerId);
        if (familiarAgentId != null && familiarAgentId > 0) {
            for (CsAgentProfile candidate : candidates) {
                if (familiarAgentId.equals(candidate.getUserId())) {
                    return candidate;
                }
            }
        }

        // Least load (and lowest utilization ratio)
        return candidates.stream()
                .min(Comparator
                        .comparingInt((CsAgentProfile a) -> a.getCurrentLoad() != null ? a.getCurrentLoad() : 0)
                        .thenComparingDouble(a -> {
                            int max = Math.max(1, a.getMaxConcurrent() != null ? a.getMaxConcurrent() : CsAgentProfileService.DEFAULT_MAX_CONCURRENT);
                            int load = a.getCurrentLoad() != null ? a.getCurrentLoad() : 0;
                            return (double) load / max;
                        }))
                .orElse(candidates.get(0));
    }

    private CsQueueStatusResp assignSessionToAgent(CsSession session,
                                                   CsAgentProfile agent,
                                                   String fromType,
                                                   Long fromAgentId,
                                                   String fromAgentUuid,
                                                   String transferType,
                                                   String reason) {
        String skillGroup = normalizeSkillGroup(session.getSkillGroup());
        removeFromAllQueues(session.getUuid());

        session.setStatus(CsSessionStatusEnum.AGENT_SERVING.getValue());
        session.setAssignedAgentId(agent.getUserId());
        session.setAssignedAgentUuid(agent.getUserUuid());
        session.setLastMessageTime(LocalDateTime.now());
        csSessionMapper.updateById(session);

        csAgentProfileService.incrementLoad(agent.getUserId());
        recordTransferLog(session, fromType, fromAgentId, fromAgentUuid,
                "AGENT", agent.getUserId(), agent.getUserUuid(), skillGroup, reason);

        CsMessageResp sysMsg = persistSystemNotice(session, "SESSION_ASSIGNED",
                "人工客服「" + agent.getDisplayName() + "」已接入会话，很高兴为您服务！", reason, skillGroup);

        Map<String, Object> assignedData = new LinkedHashMap<>();
        assignedData.put("sessionUuid", session.getUuid());
        assignedData.put("status", CsSessionStatusEnum.AGENT_SERVING.getValue());
        assignedData.put("agentUuid", agent.getUserUuid());
        assignedData.put("agentName", agent.getDisplayName());
        assignedData.put("skillGroup", skillGroup);
        assignedData.put("aiSummary", StringUtils.defaultString(session.getAiSummary()));
        assignedData.put("transferType", transferType);
        assignedData.put("systemMessage", sysMsg);

        if (wsBroadcaster != null) {
            CsWsFrame frame = CsWsFrame.of(CsWsEventType.SESSION_ASSIGNED, session.getUuid(), assignedData);
            wsBroadcaster.sendToCustomer(session.getCustomerUuid(), frame);
            pushMessageToCustomer(session, sysMsg);
            wsBroadcaster.sendToAgent(agent.getUserUuid(), frame);
            broadcastQueueUpdated(skillGroup, session.getUuid(), "CLAIMED", getQueueLength(skillGroup));
        }

        // Async Copilot summary generation on takeover
        if (csCopilotService != null) {
            csCopilotService.generateAndPushSummaryAsync(session.getUuid(), agent.getUserUuid());
        }

        return CsQueueStatusResp.builder()
                .sessionUuid(session.getUuid())
                .status(CsSessionStatusEnum.AGENT_SERVING.getValue())
                .skillGroup(skillGroup)
                .position(0)
                .queueLength(getQueueLength(skillGroup))
                .estimatedWaitSeconds(0)
                .assignedAgentUuid(agent.getUserUuid())
                .assignedAgentName(agent.getDisplayName())
                .onlineAgentCount(csAgentProfileService.countOnlineAgents())
                .suggestTicket(false)
                .reason(reason)
                .build();
    }

    private CsSession popNextWaitingSession(List<String> skillGroups) {
        if (stringRedisTemplate == null) {
            return null;
        }
        for (String sg : skillGroups) {
            String key = buildQueueRedisKey(sg);
            Set<String> top = stringRedisTemplate.opsForZSet().range(key, 0, 4);
            if (top == null || top.isEmpty()) {
                continue;
            }
            for (String sessionUuid : top) {
                CsSession session = csSessionMapper.selectOne(new LambdaQueryWrapper<CsSession>()
                        .eq(CsSession::getUuid, sessionUuid)
                        .eq(CsSession::getIsDeleted, false));
                if (session == null || !CsSessionStatusEnum.QUEUING.getValue().equals(session.getStatus())) {
                    stringRedisTemplate.opsForZSet().remove(key, sessionUuid);
                    continue;
                }
                Long removed = stringRedisTemplate.opsForZSet().remove(key, sessionUuid);
                if (removed != null && removed > 0) {
                    return session;
                }
            }
        }
        return null;
    }

    private Long findLastServingAgentId(Long customerId) {
        if (customerId == null || customerId <= 0 || csSessionMapper == null) {
            return null;
        }
        CsSession last = csSessionMapper.selectOne(new LambdaQueryWrapper<CsSession>()
                .eq(CsSession::getCustomerId, customerId)
                .gt(CsSession::getAssignedAgentId, 0L)
                .eq(CsSession::getIsDeleted, false)
                .orderByDesc(CsSession::getUpdateTime)
                .last("limit 1"));
        return last != null ? last.getAssignedAgentId() : null;
    }

    private String resolveEffectiveSkillGroup(String requested, String existing, String vipLevel) {
        if (StringUtils.isNotBlank(requested)) {
            CsSkillGroupEnum parsed = CsSkillGroupEnum.fromValue(requested);
            if (parsed != null) {
                if (parsed == CsSkillGroupEnum.GENERAL && CsVipLevelEnum.VIP.getValue().equalsIgnoreCase(vipLevel)) {
                    return CsSkillGroupEnum.VIP.getValue();
                }
                return parsed.getValue();
            }
        }
        if (CsVipLevelEnum.VIP.getValue().equalsIgnoreCase(vipLevel)) {
            return CsSkillGroupEnum.VIP.getValue();
        }
        return normalizeSkillGroup(existing);
    }

    private CsQueueStatusResp buildQueueStatus(CsSession session, String skillGroup, String reason) {
        String queueKey = buildQueueRedisKey(skillGroup);
        Long rank = null;
        Long size = 0L;
        if (stringRedisTemplate != null) {
            try {
                rank = stringRedisTemplate.opsForZSet().rank(queueKey, session.getUuid());
                size = stringRedisTemplate.opsForZSet().zCard(queueKey);
            } catch (Exception e) {
                log.debug("Redis queue rank check failed: {}", e.getMessage());
            }
        }
        int position = rank != null ? rank.intValue() + 1 : 1;
        long total = size != null && size > 0 ? size : position;
        int onlineCount = csAgentProfileService.countOnlineAgents();
        return CsQueueStatusResp.builder()
                .sessionUuid(session.getUuid())
                .status(session.getStatus())
                .skillGroup(skillGroup)
                .position(position)
                .queueLength(total)
                .estimatedWaitSeconds(position * ESTIMATED_SECONDS_PER_SLOT)
                .assignedAgentUuid("")
                .assignedAgentName("")
                .onlineAgentCount(onlineCount)
                .suggestTicket(onlineCount == 0)
                .reason(StringUtils.defaultString(reason))
                .build();
    }

    private void enqueueRedis(String queueKey, String sessionUuid, double score) {
        if (stringRedisTemplate == null || StringUtils.isBlank(sessionUuid)) {
            return;
        }
        try {
            stringRedisTemplate.opsForZSet().add(queueKey, sessionUuid, score);
        } catch (Exception e) {
            log.warn("Failed to enqueue session {} to Redis {}: {}", sessionUuid, queueKey, e.getMessage());
        }
    }

    private void removeFromAllQueues(String sessionUuid) {
        if (stringRedisTemplate == null || StringUtils.isBlank(sessionUuid)) {
            return;
        }
        for (String sg : SKILL_PRIORITY_ORDER) {
            try {
                stringRedisTemplate.opsForZSet().remove(buildQueueRedisKey(sg), sessionUuid);
            } catch (Exception e) {
                log.debug("Failed to remove {} from queue {}: {}", sessionUuid, sg, e.getMessage());
            }
        }
    }

    private long getQueueLength(String skillGroup) {
        if (stringRedisTemplate == null) {
            return 0L;
        }
        try {
            Long card = stringRedisTemplate.opsForZSet().zCard(buildQueueRedisKey(skillGroup));
            return card != null ? card : 0L;
        } catch (Exception e) {
            return 0L;
        }
    }

    private void recordTransferLog(CsSession session,
                                   String fromType,
                                   Long fromAgentId,
                                   String fromAgentUuid,
                                   String toType,
                                   Long toAgentId,
                                   String toAgentUuid,
                                   String toSkillGroup,
                                   String reason) {
        if (transferLogMapper == null || session == null) {
            return;
        }
        CsSessionTransferLog logRow = new CsSessionTransferLog();
        logRow.setUuid(UuidUtil.createShort());
        logRow.setSessionId(session.getId());
        logRow.setSessionUuid(session.getUuid());
        logRow.setFromType(StringUtils.defaultString(fromType));
        logRow.setFromAgentId(fromAgentId != null ? fromAgentId : 0L);
        logRow.setFromAgentUuid(StringUtils.defaultString(fromAgentUuid));
        logRow.setToType(StringUtils.defaultString(toType));
        logRow.setToAgentId(toAgentId != null ? toAgentId : 0L);
        logRow.setToAgentUuid(StringUtils.defaultString(toAgentUuid));
        logRow.setToSkillGroup(StringUtils.defaultString(toSkillGroup));
        logRow.setReason(StringUtils.abbreviate(StringUtils.defaultString(reason), 480));
        transferLogMapper.insert(logRow);
    }

    private CsMessageResp persistSystemNotice(CsSession session,
                                              String eventType,
                                              String content,
                                              String reason,
                                              String skillGroup) {
        ObjectNode payload = CsCardPayloadBuilder.buildSystemEventCard(
                eventType, content, reason, skillGroup, false, false, null, JsonUtil.createObjectNode());
        CsMessage msg = new CsMessage();
        msg.setUuid(UuidUtil.createShort());
        msg.setSessionId(session.getId());
        msg.setSessionUuid(session.getUuid());
        msg.setSenderType(CsSenderTypeEnum.SYSTEM.getValue());
        msg.setSenderId(0L);
        msg.setSenderUuid("");
        msg.setMsgType(CsMessageTypeEnum.SYSTEM_EVENT.getValue());
        msg.setContent(content);
        msg.setPayload(payload);
        msg.setRefSources(JsonUtil.createArrayNode());
        msg.setToolCalls(JsonUtil.createArrayNode());
        msg.setFeedback(CsMessageFeedbackEnum.NONE.getValue());
        msg.setIsHitKb(false);
        msg.setKbTopScore(BigDecimal.ZERO);
        csMessageMapper.insert(msg);
        return csMessageService.toResp(msg);
    }

    private void pushQueuePositionToCustomer(CsSession session, CsQueueStatusResp status) {
        if (wsBroadcaster == null || session == null) {
            return;
        }
        wsBroadcaster.sendToCustomer(session.getCustomerUuid(),
                CsWsFrame.of(CsWsEventType.QUEUE_POSITION, session.getUuid(), status));
    }

    private void pushMessageToCustomer(CsSession session, CsMessageResp message) {
        if (wsBroadcaster == null || session == null || message == null) {
            return;
        }
        wsBroadcaster.sendToCustomer(session.getCustomerUuid(),
                CsWsFrame.of(CsWsEventType.MSG_NEW, session.getUuid(), Map.of("message", message)));
    }

    private void broadcastQueueUpdated(String skillGroup, String sessionUuid, String action, long queueLength) {
        if (wsBroadcaster == null) {
            return;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("skillGroup", skillGroup);
        data.put("sessionUuid", sessionUuid);
        data.put("action", action);
        data.put("queueLength", queueLength);
        wsBroadcaster.broadcastToAllAgents(CsWsFrame.of(CsWsEventType.QUEUE_UPDATED, sessionUuid, data));
    }

    private CsSession requireActiveSessionByUuid(String sessionUuid) {
        if (StringUtils.isBlank(sessionUuid)) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "会话 UUID 不能为空");
        }
        CsSession session = csSessionMapper.selectOne(new LambdaQueryWrapper<CsSession>()
                .eq(CsSession::getUuid, sessionUuid.trim())
                .eq(CsSession::getIsDeleted, false));
        if (session == null) {
            throw new BaseException(ErrorEnum.A_DATA_NOT_FOUND.getCode(), "会话不存在: " + sessionUuid);
        }
        return session;
    }

    private List<CsAgentSessionItemResp> enrichSessionItems(List<CsSession> sessions, boolean queuing) {
        if (sessions == null || sessions.isEmpty()) {
            return new ArrayList<>();
        }
        List<String> customerUuids = sessions.stream().map(CsSession::getCustomerUuid).filter(StringUtils::isNotBlank).distinct().toList();
        Map<String, CsCustomer> customerMap = new HashMap<>();
        if (!customerUuids.isEmpty() && csCustomerService != null) {
            csCustomerService.lambdaQuery()
                    .in(CsCustomer::getUuid, customerUuids)
                    .eq(CsCustomer::getIsDeleted, false)
                    .list()
                    .forEach(c -> customerMap.put(c.getUuid(), c));
        }

        List<Long> agentIds = sessions.stream().map(CsSession::getAssignedAgentId).filter(id -> id != null && id > 0).distinct().toList();
        Map<Long, String> agentNames = new HashMap<>();
        if (!agentIds.isEmpty() && csAgentProfileService != null) {
            csAgentProfileService.lambdaQuery()
                    .in(CsAgentProfile::getUserId, agentIds)
                    .eq(CsAgentProfile::getIsDeleted, false)
                    .list()
                    .forEach(a -> agentNames.put(a.getUserId(), a.getDisplayName()));
        }

        LocalDateTime now = LocalDateTime.now();
        List<CsAgentSessionItemResp> result = new ArrayList<>(sessions.size());
        for (CsSession s : sessions) {
            CsCustomer c = customerMap.get(s.getCustomerUuid());
            CsMessage lastMsg = csMessageMapper.selectOne(new LambdaQueryWrapper<CsMessage>()
                    .eq(CsMessage::getSessionId, s.getId())
                    .eq(CsMessage::getIsDeleted, false)
                    .orderByDesc(CsMessage::getId)
                    .last("limit 1"));
            LocalDateTime waitBase = s.getUpdateTime() != null ? s.getUpdateTime() : s.getCreateTime();
            long waitingSec = queuing && waitBase != null ? Math.max(0, Duration.between(waitBase, now).getSeconds()) : 0L;

            result.add(CsAgentSessionItemResp.builder()
                    .uuid(s.getUuid())
                    .title(s.getTitle())
                    .status(s.getStatus())
                    .skillGroup(s.getSkillGroup())
                    .assignedAgentUuid(s.getAssignedAgentUuid())
                    .assignedAgentName(agentNames.getOrDefault(s.getAssignedAgentId(), ""))
                    .customerUuid(s.getCustomerUuid())
                    .customerNickname(c != null ? c.getNickname() : "匿名访客")
                    .externalBuyerId(c != null ? c.getExternalBuyerId() : "")
                    .vipLevel(c != null ? c.getVipLevel() : CsVipLevelEnum.NORMAL.getValue())
                    .channel(c != null ? c.getChannel() : "WEB")
                    .intentCategory(s.getIntentCategory())
                    .handoffReason(s.getHandoffReason())
                    .aiSummary(s.getAiSummary())
                    .contextProductUuid(s.getContextProductUuid())
                    .contextOrderNo(s.getContextOrderNo())
                    .lastMessagePreview(lastMsg != null ? StringUtils.abbreviate(StringUtils.defaultString(lastMsg.getContent()), 60) : "")
                    .lastMessageTime(s.getLastMessageTime())
                    .waitingSeconds(waitingSec)
                    .createTime(s.getCreateTime())
                    .build());
        }
        return result;
    }

    private int vipWeight(String vipLevel) {
        if (CsVipLevelEnum.VIP.getValue().equalsIgnoreCase(vipLevel)) return 4;
        if (CsVipLevelEnum.GOLD.getValue().equalsIgnoreCase(vipLevel)) return 3;
        if (CsVipLevelEnum.SILVER.getValue().equalsIgnoreCase(vipLevel)) return 2;
        return 1;
    }
}
