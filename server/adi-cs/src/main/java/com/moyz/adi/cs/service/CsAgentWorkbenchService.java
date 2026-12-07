package com.moyz.adi.cs.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.moyz.adi.common.entity.User;
import com.moyz.adi.common.enums.ErrorEnum;
import com.moyz.adi.common.enums.UserRoleEnum;
import com.moyz.adi.common.exception.BaseException;
import com.moyz.adi.common.memory.shortterm.RedisChatMemoryStore;
import com.moyz.adi.common.util.JsonUtil;
import com.moyz.adi.common.util.UuidUtil;
import com.moyz.adi.cs.card.CsCardPayloadBuilder;
import com.moyz.adi.cs.dto.CsAgentSendMsgReq;
import com.moyz.adi.cs.dto.CsAgentSessionDetailResp;
import com.moyz.adi.cs.dto.CsMessageResp;
import com.moyz.adi.cs.dto.CsSessionResp;
import com.moyz.adi.cs.dto.CsTicketCreateReq;
import com.moyz.adi.cs.dto.CsTicketDetailResp;
import com.moyz.adi.cs.dto.CsTicketDraftReq;
import com.moyz.adi.cs.dto.CsTransferLogResp;
import com.moyz.adi.cs.dto.CsVisitorResp;
import com.moyz.adi.cs.entity.CsBot;
import com.moyz.adi.cs.entity.CsCustomer;
import com.moyz.adi.cs.entity.CsMessage;
import com.moyz.adi.cs.entity.CsSession;
import com.moyz.adi.cs.entity.CsSessionTransferLog;
import com.moyz.adi.cs.enums.CsMessageFeedbackEnum;
import com.moyz.adi.cs.enums.CsMessageTypeEnum;
import com.moyz.adi.cs.enums.CsSenderTypeEnum;
import com.moyz.adi.cs.enums.CsSessionStatusEnum;
import com.moyz.adi.cs.mapper.CsMessageMapper;
import com.moyz.adi.cs.mapper.CsSessionMapper;
import com.moyz.adi.cs.mapper.CsSessionTransferLogMapper;
import com.moyz.adi.cs.memory.CsLongTermMemoryService;
import com.moyz.adi.cs.ws.CsWsEventType;
import com.moyz.adi.cs.ws.CsWsFrame;
import com.moyz.adi.cs.ws.CsWsRedisBroadcaster;
import com.moyz.adi.ecommerce.dto.EcAfterSaleDto;
import com.moyz.adi.ecommerce.dto.EcOrderDto;
import com.moyz.adi.ecommerce.port.EcommerceQueryPort;
import dev.langchain4j.data.message.AiMessage;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 人工坐席工作台聚合服务：
 * <ul>
 *   <li>坐席实时消息发送（同步写入 {@code cs_message} + {@code RedisChatMemoryStore} + Redis Pub/Sub 实时推送买家）；</li>
 *   <li>右栏买家画像/长期记忆 + 订单/售后列表 + 转接日志聚合查询；</li>
 *   <li>一键建工单草稿回执（为 Phase 5 工单中心提供平滑入口）。</li>
 * </ul>
 */
@Slf4j
@Service
public class CsAgentWorkbenchService {

    private static final DateTimeFormatter TICKET_NO_FMT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    @Resource
    private CsSessionMapper csSessionMapper;

    @Resource
    private CsMessageMapper csMessageMapper;

    @Resource
    private CsSessionTransferLogMapper transferLogMapper;

    @Resource
    private CsSessionService csSessionService;

    @Resource
    private CsMessageService csMessageService;

    @Resource
    private CsCustomerService csCustomerService;

    @Resource
    private CsBotService csBotService;

    @Resource
    private CsLongTermMemoryService csLongTermMemoryService;

    @Resource
    private EcommerceQueryPort ecommerceQueryPort;

    @Resource
    private RedisChatMemoryStore redisChatMemoryStore;

    @Resource
    private CsWsRedisBroadcaster wsBroadcaster;

    @Resource
    private CsTicketService csTicketService;

    public Page<CsMessageResp> listSessionMessages(User agentUser, String sessionUuid, int currentPage, int pageSize) {
        CsSession session = requireReadableSession(agentUser, sessionUuid);
        int safePage = Math.max(1, currentPage);
        int safeSize = Math.min(100, Math.max(1, pageSize));
        Page<CsMessage> page = csMessageService.page(new Page<>(safePage, safeSize), new LambdaQueryWrapper<CsMessage>()
                .eq(CsMessage::getSessionId, session.getId())
                .eq(CsMessage::getIsDeleted, false)
                .orderByAsc(CsMessage::getId));
        Page<CsMessageResp> resp = new Page<>(page.getCurrent(), page.getSize(), page.getTotal());
        resp.setRecords(page.getRecords().stream().map(csMessageService::toResp).toList());
        return resp;
    }

    /**
     * 人工坐席发送回复消息，并同步写入 {@link RedisChatMemoryStore} 保障退回 AI 后上下文完全连续。
     */
    @Transactional(rollbackFor = Exception.class)
    public CsMessageResp sendAgentMessage(User agentUser, String sessionUuid, CsAgentSendMsgReq req) {
        if (req == null || StringUtils.isBlank(req.getContent())) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "消息内容不能为空");
        }
        CsSession session = requireWritableAgentSession(agentUser, sessionUuid);
        CsMessageTypeEnum msgType = resolveAgentMsgType(req.getMsgType());

        CsMessage msg = new CsMessage();
        msg.setUuid(UuidUtil.createShort());
        msg.setSessionId(session.getId());
        msg.setSessionUuid(session.getUuid());
        msg.setSenderType(CsSenderTypeEnum.AGENT.getValue());
        msg.setSenderId(agentUser.getId());
        msg.setSenderUuid(StringUtils.defaultString(agentUser.getUuid()));
        msg.setMsgType(msgType.getValue());
        msg.setContent(req.getContent().trim());
        msg.setPayload(req.getPayload() != null ? req.getPayload() : JsonUtil.createObjectNode());
        msg.setRefSources(JsonUtil.createArrayNode());
        msg.setToolCalls(JsonUtil.createArrayNode());
        msg.setFeedback(CsMessageFeedbackEnum.NONE.getValue());
        msg.setIsHitKb(false);
        msg.setKbTopScore(BigDecimal.ZERO);
        csMessageMapper.insert(msg);

        CsSession patch = new CsSession();
        patch.setId(session.getId());
        patch.setLastMessageTime(LocalDateTime.now());
        csSessionMapper.updateById(patch);

        // Critical Phase 4 requirement: sync agent reply into RedisChatMemoryStore for AI handback continuity
        if (redisChatMemoryStore != null) {
            try {
                String memoryText = msgType == CsMessageTypeEnum.IMAGE
                        ? "[人工客服发送图片] " + msg.getContent()
                        : "[人工客服] " + msg.getContent();
                redisChatMemoryStore.appendMessage(session.getUuid(), AiMessage.from(memoryText));
            } catch (Exception e) {
                log.warn("Failed to append agent message to RedisChatMemoryStore, sessionUuid={}: {}", session.getUuid(), e.getMessage());
            }
        }

        CsMessageResp resp = csMessageService.toResp(msg);
        if (wsBroadcaster != null) {
            CsWsFrame frame = CsWsFrame.of(CsWsEventType.MSG_NEW, session.getUuid(), Map.of("message", resp));
            wsBroadcaster.sendToCustomer(session.getCustomerUuid(), frame);
            if (StringUtils.isNotBlank(session.getAssignedAgentUuid())) {
                wsBroadcaster.sendToAgent(session.getAssignedAgentUuid(), frame);
            }
        }
        return resp;
    }

    /**
     * 获取坐席工作台右栏完整视图：买家档案、长期画像记忆、关联订单与售后单、转接审计日志与 AI 摘要。
     */
    public CsAgentSessionDetailResp getSessionDetail(User agentUser, String sessionUuid) {
        CsSession session = requireReadableSession(agentUser, sessionUuid);
        CsBot bot = StringUtils.isNotBlank(session.getBotUuid()) ? csBotService.findByUuid(session.getBotUuid()) : null;
        CsSessionResp sessionResp = csSessionService.toResp(session, bot != null ? bot.getName() : "");

        CsCustomer customer = csCustomerService.findActiveByUuid(session.getCustomerUuid());
        CsVisitorResp customerResp = customer != null ? csCustomerService.toResp(customer, false) : null;

        List<String> semanticFacts = List.of();
        List<String> episodicEvents = List.of();
        if (customer != null && csLongTermMemoryService != null) {
            CsLongTermMemoryService.CsMemorySnapshot mem = csLongTermMemoryService.loadMemorySnapshot(
                    customer.getId(), session.getBotId(), session.getTitle());
            semanticFacts = mem.getBuyerSemanticFacts();
            episodicEvents = mem.getBuyerEpisodicEvents();
        }

        List<EcOrderDto> orders = List.of();
        List<EcAfterSaleDto> afterSales = List.of();
        if (customer != null && StringUtils.isNotBlank(customer.getExternalBuyerId()) && ecommerceQueryPort != null) {
            try {
                Page<EcOrderDto> orderPage = ecommerceQueryPort.listBuyerOrders(customer.getExternalBuyerId(), null, 1, 10);
                orders = orderPage != null && orderPage.getRecords() != null ? orderPage.getRecords() : List.of();
                afterSales = ecommerceQueryPort.listBuyerAfterSales(customer.getExternalBuyerId(), null);
            } catch (Exception e) {
                log.debug("Failed to load buyer orders/after-sales for workbench: {}", e.getMessage());
            }
        }

        List<CsTransferLogResp> logs = transferLogMapper.selectList(new LambdaQueryWrapper<CsSessionTransferLog>()
                        .eq(CsSessionTransferLog::getSessionId, session.getId())
                        .eq(CsSessionTransferLog::getIsDeleted, false)
                        .orderByAsc(CsSessionTransferLog::getId))
                .stream()
                .map(row -> CsTransferLogResp.builder()
                        .uuid(row.getUuid())
                        .sessionUuid(row.getSessionUuid())
                        .fromType(row.getFromType())
                        .fromAgentUuid(row.getFromAgentUuid())
                        .toType(row.getToType())
                        .toAgentUuid(row.getToAgentUuid())
                        .toSkillGroup(row.getToSkillGroup())
                        .reason(row.getReason())
                        .createTime(row.getCreateTime())
                        .build())
                .toList();

        return CsAgentSessionDetailResp.builder()
                .session(sessionResp)
                .customer(customerResp)
                .buyerSemanticFacts(semanticFacts)
                .buyerEpisodicEvents(episodicEvents)
                .orders(orders)
                .afterSales(afterSales)
                .transferLogs(logs)
                .aiSummary(StringUtils.defaultString(session.getAiSummary()))
                .build();
    }

    /**
     * 一键建工单入口（Phase 5 已升级：正式落库 {@code cs_ticket} / {@code cs_ticket_log}，自动带入会话上下文与附件，
     * 并通过 SYSTEM_EVENT + TICKET_UPDATED 实时同步买家与坐席）。
     */
    @Transactional(rollbackFor = Exception.class)
    public CsMessageResp createTicketDraft(User agentUser, String sessionUuid, CsTicketDraftReq req) {
        CsSession session = requireReadableSession(agentUser, sessionUuid);
        String title = req != null && StringUtils.isNotBlank(req.getTitle()) ? req.getTitle().trim() : "售后跟进工单";
        String category = req != null && StringUtils.isNotBlank(req.getCategory()) ? req.getCategory().trim().toUpperCase() : "OTHER";
        String priority = req != null && StringUtils.isNotBlank(req.getPriority()) ? req.getPriority().trim().toUpperCase() : "P2";
        String description = req != null ? StringUtils.trimToEmpty(req.getDescription()) : "";
        String orderNo = req != null && StringUtils.isNotBlank(req.getOrderNo())
                ? req.getOrderNo().trim()
                : StringUtils.defaultString(session.getContextOrderNo());

        if (csTicketService != null) {
            CsTicketCreateReq createReq = CsTicketCreateReq.builder()
                    .sessionUuid(session.getUuid())
                    .orderNo(orderNo)
                    .source("AGENT_TRANSFER")
                    .category(category)
                    .priority(priority)
                    .title(title)
                    .description(description)
                    .build();
            CsTicketDetailResp created = csTicketService.createTicketFromAgent(agentUser, session.getUuid(), createReq);
            CsMessage latest = csMessageMapper.selectOne(new LambdaQueryWrapper<CsMessage>()
                    .eq(CsMessage::getSessionId, session.getId())
                    .eq(CsMessage::getMsgType, CsMessageTypeEnum.SYSTEM_EVENT.getValue())
                    .eq(CsMessage::getIsDeleted, false)
                    .orderByDesc(CsMessage::getId)
                    .last("limit 1"));
            if (latest != null) {
                return csMessageService.toResp(latest);
            }
            // Fallback response envelope if session message query returns null in mock tests
            ObjectNode data = JsonUtil.createObjectNode();
            if (created != null && created.getTicket() != null) {
                data.put("ticketUuid", created.getTicket().getUuid());
                data.put("ticketNo", created.getTicket().getTicketNo());
                data.put("status", created.getTicket().getStatus());
            }
            CsMessageResp fallbackResp = new CsMessageResp();
            fallbackResp.setUuid(UuidUtil.createShort());
            fallbackResp.setSessionUuid(session.getUuid());
            fallbackResp.setSenderType(CsSenderTypeEnum.SYSTEM.getValue());
            fallbackResp.setMsgType(CsMessageTypeEnum.SYSTEM_EVENT.getValue());
            fallbackResp.setContent("已为您创建跟进工单：" + title);
            fallbackResp.setPayload(CsCardPayloadBuilder.buildSystemEventCard(
                    "TICKET_CREATED", "已创建跟进工单", category, session.getSkillGroup(), false, false, null, data));
            return fallbackResp;
        }

        String ticketNo = "TKT" + LocalDateTime.now().format(TICKET_NO_FMT) + UuidUtil.createShort().substring(0, 4).toUpperCase();

        ObjectNode data = JsonUtil.createObjectNode();
        data.put("ticketNo", ticketNo);
        data.put("category", category);
        data.put("priority", priority);
        data.put("title", title);
        data.put("description", description);
        data.put("orderNo", orderNo);
        data.put("createdByAgentUuid", StringUtils.defaultString(agentUser.getUuid()));

        String text = String.format("已为您创建客服跟进工单 %s（类型：%s / 优先级：%s）：%s%s",
                ticketNo, category, priority, title,
                StringUtils.isNotBlank(orderNo) ? "，关联订单：" + orderNo : "");

        ObjectNode payload = CsCardPayloadBuilder.buildSystemEventCard(
                "TICKET_DRAFT_CREATED", "已创建跟进工单 " + ticketNo, category, session.getSkillGroup(),
                false, false, null, data);

        CsMessage msg = new CsMessage();
        msg.setUuid(UuidUtil.createShort());
        msg.setSessionId(session.getId());
        msg.setSessionUuid(session.getUuid());
        msg.setSenderType(CsSenderTypeEnum.SYSTEM.getValue());
        msg.setSenderId(agentUser.getId());
        msg.setSenderUuid(StringUtils.defaultString(agentUser.getUuid()));
        msg.setMsgType(CsMessageTypeEnum.SYSTEM_EVENT.getValue());
        msg.setContent(text);
        msg.setPayload(payload);
        msg.setRefSources(JsonUtil.createArrayNode());
        msg.setToolCalls(JsonUtil.createArrayNode());
        msg.setFeedback(CsMessageFeedbackEnum.NONE.getValue());
        msg.setIsHitKb(false);
        msg.setKbTopScore(BigDecimal.ZERO);
        csMessageMapper.insert(msg);

        CsMessageResp resp = csMessageService.toResp(msg);
        if (wsBroadcaster != null) {
            CsWsFrame frame = CsWsFrame.of(CsWsEventType.MSG_NEW, session.getUuid(), Map.of("message", resp));
            wsBroadcaster.sendToCustomer(session.getCustomerUuid(), frame);
            if (StringUtils.isNotBlank(session.getAssignedAgentUuid())) {
                wsBroadcaster.sendToAgent(session.getAssignedAgentUuid(), frame);
            }
        }
        return resp;
    }

    public CsSession requireReadableSession(User agentUser, String sessionUuid) {
        CsSession session = csSessionMapper.selectOne(new LambdaQueryWrapper<CsSession>()
                .eq(CsSession::getUuid, StringUtils.trimToEmpty(sessionUuid))
                .eq(CsSession::getIsDeleted, false));
        if (session == null) {
            throw new BaseException(ErrorEnum.A_DATA_NOT_FOUND.getCode(), "会话不存在: " + sessionUuid);
        }
        if (agentUser.hasAnyRole(UserRoleEnum.ADMIN)) {
            return session;
        }
        // Agents may view sessions assigned to them or currently in QUEUING pool
        if (CsSessionStatusEnum.QUEUING.getValue().equals(session.getStatus())
                || Objects.equals(session.getAssignedAgentId(), agentUser.getId())) {
            return session;
        }
        throw new BaseException(ErrorEnum.A_USER_NOT_AUTH.getCode(), "无权查看其他坐席正在接待的会话");
    }

    private CsSession requireWritableAgentSession(User agentUser, String sessionUuid) {
        CsSession session = requireReadableSession(agentUser, sessionUuid);
        if (!CsSessionStatusEnum.AGENT_SERVING.getValue().equals(session.getStatus())) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "仅人工接待中的会话允许坐席发送消息（请先抢单接入）");
        }
        if (!agentUser.hasAnyRole(UserRoleEnum.ADMIN) && !Objects.equals(session.getAssignedAgentId(), agentUser.getId())) {
            throw new BaseException(ErrorEnum.A_USER_NOT_AUTH.getCode(), "该会话当前由其他坐席接待");
        }
        return session;
    }

    private CsMessageTypeEnum resolveAgentMsgType(String raw) {
        if (StringUtils.isBlank(raw)) {
            return CsMessageTypeEnum.TEXT;
        }
        CsMessageTypeEnum parsed = CsMessageTypeEnum.fromValue(raw);
        if (parsed == null) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "不支持的消息类型: " + raw);
        }
        return parsed;
    }
}
