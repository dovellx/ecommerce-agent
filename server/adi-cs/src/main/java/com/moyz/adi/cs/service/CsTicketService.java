package com.moyz.adi.cs.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.moyz.adi.common.entity.User;
import com.moyz.adi.common.enums.ErrorEnum;
import com.moyz.adi.common.enums.UserRoleEnum;
import com.moyz.adi.common.exception.BaseException;
import com.moyz.adi.common.service.UserService;
import com.moyz.adi.common.util.JsonUtil;
import com.moyz.adi.common.util.LocalDateTimeUtil;
import com.moyz.adi.common.util.UuidUtil;
import com.moyz.adi.cs.auth.CsVisitorPrincipal;
import com.moyz.adi.cs.card.CsCardPayloadBuilder;
import com.moyz.adi.cs.dto.CsMessageResp;
import com.moyz.adi.cs.dto.CsTicketAssignReq;
import com.moyz.adi.cs.dto.CsTicketAssigneeResp;
import com.moyz.adi.cs.dto.CsTicketCreateReq;
import com.moyz.adi.cs.dto.CsTicketDetailResp;
import com.moyz.adi.cs.dto.CsTicketLogResp;
import com.moyz.adi.cs.dto.CsTicketReplyReq;
import com.moyz.adi.cs.dto.CsTicketResp;
import com.moyz.adi.cs.dto.CsTicketSearchReq;
import com.moyz.adi.cs.dto.CsTicketStatsResp;
import com.moyz.adi.cs.dto.CsTicketUpdateStatusReq;
import com.moyz.adi.cs.entity.CsAgentProfile;
import com.moyz.adi.cs.entity.CsCustomer;
import com.moyz.adi.cs.entity.CsMessage;
import com.moyz.adi.cs.entity.CsSession;
import com.moyz.adi.cs.entity.CsTicket;
import com.moyz.adi.cs.entity.CsTicketLog;
import com.moyz.adi.cs.enums.CsMessageFeedbackEnum;
import com.moyz.adi.cs.enums.CsMessageTypeEnum;
import com.moyz.adi.cs.enums.CsSenderTypeEnum;
import com.moyz.adi.cs.enums.CsTicketCategoryEnum;
import com.moyz.adi.cs.enums.CsTicketPriorityEnum;
import com.moyz.adi.cs.enums.CsTicketSourceEnum;
import com.moyz.adi.cs.enums.CsTicketStatusEnum;
import com.moyz.adi.cs.mapper.CsMessageMapper;
import com.moyz.adi.cs.mapper.CsSessionMapper;
import com.moyz.adi.cs.mapper.CsTicketLogMapper;
import com.moyz.adi.cs.mapper.CsTicketMapper;
import com.moyz.adi.cs.ws.CsWsEventType;
import com.moyz.adi.cs.ws.CsWsFrame;
import com.moyz.adi.cs.ws.CsWsRedisBroadcaster;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 客服工单闭环核心服务：
 * <ul>
 *   <li>支持三大建单入口：买家离线/排队留言建单、AI 复杂售后自动升级建单、坐席工作台一键转单（带入会话与附件）；</li>
 *   <li>严格状态机流转：OPEN -> ASSIGNED -> IN_PROGRESS -> PENDING_CUSTOMER -> RESOLVED -> CLOSED；</li>
 *   <li>工单创建、状态变更、处理回复实时通过 WebSocket + SYSTEM_EVENT 消息卡片回推买家；</li>
 *   <li>配合 {@code Jobs.java} 执行定时 SLA 巡检与超时/临期预警广播。</li>
 * </ul>
 */
@Slf4j
@Service
public class CsTicketService extends ServiceImpl<CsTicketMapper, CsTicket> {

    private static final DateTimeFormatter TICKET_NO_FMT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final long SLA_WARNING_MINUTES = 30L;
    private static final List<String> ACTIVE_SLA_STATUSES = List.of(
            CsTicketStatusEnum.OPEN.getValue(),
            CsTicketStatusEnum.ASSIGNED.getValue(),
            CsTicketStatusEnum.IN_PROGRESS.getValue(),
            CsTicketStatusEnum.PENDING_CUSTOMER.getValue()
    );

    @Resource
    private CsTicketLogMapper csTicketLogMapper;

    @Resource
    private CsSessionMapper csSessionMapper;

    @Resource
    private CsMessageMapper csMessageMapper;

    @Resource
    private CsCustomerService csCustomerService;

    @Resource
    private CsMessageService csMessageService;

    @Resource
    private CsAgentProfileService csAgentProfileService;

    @Resource
    private UserService userService;

    @Resource
    private CsWsRedisBroadcaster wsBroadcaster;

    /**
     * 建单入口 1：买家离线/排队超时留言建单（或点击 AI 引导卡片一键建单）。
     */
    @Transactional(rollbackFor = Exception.class)
    public CsTicketDetailResp createTicketForCustomer(CsVisitorPrincipal visitor, CsTicketCreateReq req) {
        if (visitor == null) {
            throw new BaseException(ErrorEnum.A_USER_NOT_AUTH.getCode(), "访客身份无效");
        }
        if (req == null || StringUtils.isBlank(req.getTitle())) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "请填写工单标题");
        }

        CsSession session = null;
        if (StringUtils.isNotBlank(req.getSessionUuid())) {
            session = findActiveSessionByUuid(req.getSessionUuid());
            if (session != null && !Objects.equals(session.getCustomerId(), visitor.getCustomerId())) {
                throw new BaseException(ErrorEnum.A_USER_NOT_AUTH.getCode(), "无权关联他人会话");
            }
        }

        CsTicketSourceEnum source = CsTicketSourceEnum.fromValueOrDefault(req.getSource(), CsTicketSourceEnum.CUSTOMER_OFFLINE);
        if (source == CsTicketSourceEnum.AGENT_TRANSFER) {
            source = CsTicketSourceEnum.CUSTOMER_OFFLINE;
        }
        CsTicketCategoryEnum category = CsTicketCategoryEnum.fromValueOrDefault(req.getCategory(), CsTicketCategoryEnum.OTHER);
        CsTicketPriorityEnum priority = CsTicketPriorityEnum.fromValueOrDefault(req.getPriority(),
                "VIP".equalsIgnoreCase(visitor.getVipLevel()) ? CsTicketPriorityEnum.P2 : CsTicketPriorityEnum.P3);

        List<String> attachments = mergeAttachments(req.getAttachments(), session != null ? collectSessionImages(session.getId()) : List.of());

        String orderNo = StringUtils.isNotBlank(req.getOrderNo())
                ? req.getOrderNo().trim()
                : (session != null ? StringUtils.defaultString(session.getContextOrderNo()) : "");

        CsTicket ticket = buildBaseTicket(
                session,
                visitor.getCustomerId(),
                visitor.getCustomerUuid(),
                StringUtils.defaultString(visitor.getExternalBuyerId()),
                orderNo,
                StringUtils.trimToEmpty(req.getAfterSaleNo()),
                source,
                category,
                priority,
                CsTicketStatusEnum.OPEN,
                req.getTitle().trim(),
                StringUtils.trimToEmpty(req.getDescription()),
                attachments,
                null
        );
        baseMapper.insert(ticket);

        String customerName = StringUtils.defaultIfBlank(visitor.getNickname(), "买家");
        insertLog(ticket, "CUSTOMER", visitor.getCustomerId(), visitor.getCustomerUuid(), customerName,
                "CREATED", "", ticket.getStatus(),
                String.format("买家通过「%s」提交工单：%s", source.getLabel(), ticket.getTitle()),
                attachments);

        pushTicketCardAndEvent(ticket, session, "TICKET_CREATED",
                String.format("已为您创建工单 %s（%s / %s），预计 SLA 响应截止 %s，处理进展将实时推送给您。",
                        ticket.getTicketNo(), category.getLabel(), priority.getValue(), formatTime(ticket.getSlaDeadline())),
                false);
        broadcastTicketToAllAgents(ticket, "CREATED");
        return buildDetailResp(ticket);
    }

    /**
     * 建单入口 2：AI 复杂售后 / 高风险单 / 物流异常自动升级建单。
     */
    @Transactional(rollbackFor = Exception.class)
    public CsTicketResp createTicketFromAiEscalation(CsSession session,
                                                     Long customerId,
                                                     String customerUuid,
                                                     String buyerId,
                                                     String orderNo,
                                                     String afterSaleNo,
                                                     String categoryRaw,
                                                     String priorityRaw,
                                                     String title,
                                                     String description,
                                                     List<String> evidenceImages) {
        CsTicketCategoryEnum category = CsTicketCategoryEnum.fromValueOrDefault(categoryRaw, CsTicketCategoryEnum.REFUND);
        CsTicketPriorityEnum priority = CsTicketPriorityEnum.fromValueOrDefault(priorityRaw, CsTicketPriorityEnum.P2);
        List<String> attachments = mergeAttachments(evidenceImages, session != null ? collectSessionImages(session.getId()) : List.of());

        CsTicket ticket = buildBaseTicket(
                session,
                customerId != null ? customerId : (session != null ? session.getCustomerId() : 0L),
                StringUtils.defaultIfBlank(customerUuid, session != null ? session.getCustomerUuid() : ""),
                StringUtils.defaultString(buyerId),
                StringUtils.defaultIfBlank(orderNo, session != null ? session.getContextOrderNo() : ""),
                StringUtils.defaultString(afterSaleNo),
                CsTicketSourceEnum.AI_ESCALATION,
                category,
                priority,
                CsTicketStatusEnum.OPEN,
                StringUtils.defaultIfBlank(title, "AI 复杂售后升级复核工单"),
                StringUtils.defaultString(description),
                attachments,
                null
        );
        baseMapper.insert(ticket);

        insertLog(ticket, "AI", 0L, "", "小智电商客服",
                "CREATED", "", ticket.getStatus(),
                "AI 客服识别到复杂售后/高风险争议单，自动升级生成专席复核工单。",
                attachments);

        pushTicketCardAndEvent(ticket, session, "TICKET_CREATED",
                String.format("AI 已为您自动升级创建售后工单 %s（%s / %s），专席将按 SLA 在 %s 前介入跟进。",
                        ticket.getTicketNo(), category.getLabel(), priority.getValue(), formatTime(ticket.getSlaDeadline())),
                false);
        broadcastTicketToAllAgents(ticket, "CREATED");
        return toResp(ticket, null);
    }

    /**
     * 建单入口 3：坐席工作台一键转工单（自动带入当前会话上下文、AI 摘要、订单号与聊天图片附件），
     * 也支持运营/管理员在工单中心手工建单。
     */
    @Transactional(rollbackFor = Exception.class)
    public CsTicketDetailResp createTicketFromAgent(User operator, String sessionUuid, CsTicketCreateReq req) {
        if (operator == null) {
            throw new BaseException(ErrorEnum.A_USER_NOT_AUTH.getCode(), "未登录");
        }
        String effectiveSessionUuid = StringUtils.defaultIfBlank(sessionUuid, req != null ? req.getSessionUuid() : "");
        CsSession session = StringUtils.isNotBlank(effectiveSessionUuid) ? findActiveSessionByUuid(effectiveSessionUuid) : null;

        Long customerId = 0L;
        String customerUuid = "";
        String buyerId = "";
        if (session != null) {
            customerId = session.getCustomerId();
            customerUuid = session.getCustomerUuid();
            CsCustomer c = csCustomerService != null ? csCustomerService.findActiveByUuid(customerUuid) : null;
            if (c != null) {
                buyerId = StringUtils.defaultString(c.getExternalBuyerId());
            }
        } else if (req != null && StringUtils.isNotBlank(req.getCustomerUuid()) && csCustomerService != null) {
            CsCustomer c = csCustomerService.findActiveByUuid(req.getCustomerUuid());
            if (c != null) {
                customerId = c.getId();
                customerUuid = c.getUuid();
                buyerId = StringUtils.defaultString(c.getExternalBuyerId());
            }
        }

        CsTicketCategoryEnum category = CsTicketCategoryEnum.fromValueOrDefault(req != null ? req.getCategory() : null, CsTicketCategoryEnum.OTHER);
        CsTicketPriorityEnum priority = CsTicketPriorityEnum.fromValueOrDefault(req != null ? req.getPriority() : null, CsTicketPriorityEnum.P2);
        String title = req != null && StringUtils.isNotBlank(req.getTitle())
                ? req.getTitle().trim()
                : (session != null && StringUtils.isNotBlank(session.getHandoffReason())
                ? "会话转单：" + session.getHandoffReason()
                : "人工客服跟进工单");
        String description = req != null && StringUtils.isNotBlank(req.getDescription())
                ? req.getDescription().trim()
                : (session != null ? StringUtils.defaultString(session.getAiSummary()) : "");
        String orderNo = req != null && StringUtils.isNotBlank(req.getOrderNo())
                ? req.getOrderNo().trim()
                : (session != null ? StringUtils.defaultString(session.getContextOrderNo()) : "");
        String afterSaleNo = req != null ? StringUtils.trimToEmpty(req.getAfterSaleNo()) : "";

        // Bring in session image attachments automatically
        List<String> attachments = mergeAttachments(
                req != null ? req.getAttachments() : List.of(),
                session != null ? collectSessionImages(session.getId()) : List.of()
        );

        // Determine assignee (explicit target or creating agent)
        AssigneeInfo assignee = resolveAssignee(req != null ? req.getAssigneeUuid() : null, operator);
        CsTicketStatusEnum initialStatus = assignee != null ? CsTicketStatusEnum.ASSIGNED : CsTicketStatusEnum.OPEN;

        CsTicket ticket = buildBaseTicket(
                session, customerId, customerUuid, buyerId, orderNo, afterSaleNo,
                CsTicketSourceEnum.AGENT_TRANSFER, category, priority, initialStatus,
                title, description, attachments, assignee
        );
        baseMapper.insert(ticket);

        String opName = resolveOperatorDisplayName(operator);
        insertLog(ticket, "AGENT", operator.getId(), StringUtils.defaultString(operator.getUuid()), opName,
                "CREATED", "", ticket.getStatus(),
                String.format("坐席「%s」一键转建工单（%s / %s）%s",
                        opName, category.getLabel(), priority.getValue(),
                        attachments.isEmpty() ? "" : "，已自动带入 " + attachments.size() + " 份会话附件"),
                attachments);

        pushTicketCardAndEvent(ticket, session, "TICKET_CREATED",
                String.format("人工客服已为您创建跟进工单 %s（%s / %s）：%s%s",
                        ticket.getTicketNo(), category.getLabel(), priority.getValue(), ticket.getTitle(),
                        StringUtils.isNotBlank(orderNo) ? "，关联订单：" + orderNo : ""),
                true);
        return buildDetailResp(ticket);
    }

    /**
     * 买家查询“我的工单”列表（匹配当前 customerId 或当前绑定的 externalBuyerId）。
     */
    public Page<CsTicketResp> listCustomerTickets(CsVisitorPrincipal visitor, String statusFilter, int currentPage, int pageSize) {
        int safePage = Math.max(1, currentPage);
        int safeSize = Math.min(50, Math.max(1, pageSize));

        LambdaQueryWrapper<CsTicket> wrapper = new LambdaQueryWrapper<CsTicket>()
                .eq(CsTicket::getIsDeleted, false);
        if (StringUtils.isNotBlank(visitor.getExternalBuyerId())) {
            wrapper.and(w -> w.eq(CsTicket::getCustomerId, visitor.getCustomerId())
                    .or()
                    .eq(CsTicket::getBuyerId, visitor.getExternalBuyerId()));
        } else {
            wrapper.eq(CsTicket::getCustomerId, visitor.getCustomerId());
        }
        if (StringUtils.isNotBlank(statusFilter)) {
            CsTicketStatusEnum st = CsTicketStatusEnum.fromValue(statusFilter);
            if (st != null) {
                wrapper.eq(CsTicket::getStatus, st.getValue());
            }
        }
        wrapper.orderByDesc(CsTicket::getCreateTime).orderByDesc(CsTicket::getId);
        Page<CsTicket> page = baseMapper.selectPage(new Page<>(safePage, safeSize), wrapper);
        return toRespPage(page);
    }

    /**
     * 买家查看本人单个工单详情与处理进展时间线。
     */
    public CsTicketDetailResp getCustomerTicketDetail(CsVisitorPrincipal visitor, String ticketUuid) {
        CsTicket ticket = requireActiveTicketByUuid(ticketUuid);
        verifyCustomerOwnership(ticket, visitor);
        return buildDetailResp(ticket);
    }

    /**
     * 买家补充留言/上传凭证：若工单处于 PENDING_CUSTOMER 自动切回 IN_PROGRESS 并通知处理坐席。
     */
    @Transactional(rollbackFor = Exception.class)
    public CsTicketDetailResp customerReplyTicket(CsVisitorPrincipal visitor, String ticketUuid, CsTicketReplyReq req) {
        if (req == null || StringUtils.isBlank(req.getContent())) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "回复内容不能为空");
        }
        CsTicket ticket = requireActiveTicketByUuid(ticketUuid);
        verifyCustomerOwnership(ticket, visitor);
        if (CsTicketStatusEnum.CLOSED.getValue().equals(ticket.getStatus())) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "工单已关闭，如需继续咨询请发起新工单");
        }

        List<String> newAttachments = sanitizeAttachments(req.getAttachments());
        String prevStatus = ticket.getStatus();
        String nextStatus = prevStatus;
        if (CsTicketStatusEnum.PENDING_CUSTOMER.getValue().equals(prevStatus)) {
            nextStatus = CsTicketStatusEnum.IN_PROGRESS.getValue();
            ticket.setStatus(nextStatus);
        }
        if (!newAttachments.isEmpty()) {
            List<String> merged = mergeAttachments(parseJsonStringList(ticket.getAttachments()), newAttachments);
            ticket.setAttachments(toArrayNode(merged));
        }
        baseMapper.updateById(ticket);

        String customerName = StringUtils.defaultIfBlank(visitor.getNickname(), "买家");
        insertLog(ticket, "CUSTOMER", visitor.getCustomerId(), visitor.getCustomerUuid(), customerName,
                "CUSTOMER_REPLY", prevStatus, nextStatus, req.getContent().trim(), newAttachments);

        if (wsBroadcaster != null && StringUtils.isNotBlank(ticket.getAssigneeUuid())) {
            wsBroadcaster.sendToAgent(ticket.getAssigneeUuid(), CsWsFrame.of(
                    CsWsEventType.TICKET_UPDATED, ticket.getSessionUuid(),
                    Map.of("action", "CUSTOMER_REPLY", "ticket", toResp(ticket, customerName))));
        }
        return buildDetailResp(ticket);
    }

    /**
     * 管理端分页查询工单列表。
     */
    public Page<CsTicketResp> searchAdminTickets(CsTicketSearchReq req, int currentPage, int pageSize) {
        int safePage = Math.max(1, currentPage);
        int safeSize = Math.min(100, Math.max(1, pageSize));
        LambdaQueryWrapper<CsTicket> wrapper = new LambdaQueryWrapper<CsTicket>()
                .eq(CsTicket::getIsDeleted, false);

        if (req != null) {
            if (StringUtils.isNotBlank(req.getStatus())) {
                CsTicketStatusEnum st = CsTicketStatusEnum.fromValue(req.getStatus());
                if (st != null) {
                    wrapper.eq(CsTicket::getStatus, st.getValue());
                }
            }
            if (StringUtils.isNotBlank(req.getPriority())) {
                wrapper.eq(CsTicket::getPriority, req.getPriority().trim().toUpperCase());
            }
            if (StringUtils.isNotBlank(req.getCategory())) {
                wrapper.eq(CsTicket::getCategory, req.getCategory().trim().toUpperCase());
            }
            if (StringUtils.isNotBlank(req.getSource())) {
                wrapper.eq(CsTicket::getSource, req.getSource().trim().toUpperCase());
            }
            if (StringUtils.isNotBlank(req.getAssigneeUuid())) {
                wrapper.eq(CsTicket::getAssigneeUuid, req.getAssigneeUuid().trim());
            }
            if (StringUtils.isNotBlank(req.getBuyerId())) {
                wrapper.eq(CsTicket::getBuyerId, req.getBuyerId().trim());
            }
            if (Boolean.TRUE.equals(req.getSlaBreached())) {
                wrapper.eq(CsTicket::getSlaBreached, true);
            }
            if (StringUtils.isNotBlank(req.getKeyword())) {
                String kw = req.getKeyword().trim();
                wrapper.and(w -> w.like(CsTicket::getTicketNo, kw)
                        .or().like(CsTicket::getTitle, kw)
                        .or().like(CsTicket::getOrderNo, kw)
                        .or().like(CsTicket::getBuyerId, kw));
            }
        }
        wrapper.orderByDesc(CsTicket::getSlaBreached)
                .orderByAsc(CsTicket::getSlaDeadline)
                .orderByDesc(CsTicket::getId);

        Page<CsTicket> page = baseMapper.selectPage(new Page<>(safePage, safeSize), wrapper);
        return toRespPage(page);
    }

    /**
     * 管理端查看工单详情与处理日志时间线。
     */
    public CsTicketDetailResp getAdminTicketDetail(String ticketUuid) {
        CsTicket ticket = requireActiveTicketByUuid(ticketUuid);
        return buildDetailResp(ticket);
    }

    /**
     * 管理端工单汇总统计卡片数据。
     */
    public CsTicketStatsResp getTicketStats() {
        List<CsTicket> all = baseMapper.selectList(new LambdaQueryWrapper<CsTicket>()
                .eq(CsTicket::getIsDeleted, false));
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime todayStart = LocalDate.now().atStartOfDay();

        long open = 0, assigned = 0, inProgress = 0, pendingCustomer = 0, resolved = 0, closed = 0;
        long breached = 0, warning = 0, todayCreated = 0, todayResolved = 0;

        for (CsTicket t : all) {
            CsTicketStatusEnum st = CsTicketStatusEnum.fromValue(t.getStatus());
            if (st != null) {
                switch (st) {
                    case OPEN -> open++;
                    case ASSIGNED -> assigned++;
                    case IN_PROGRESS -> inProgress++;
                    case PENDING_CUSTOMER -> pendingCustomer++;
                    case RESOLVED -> resolved++;
                    case CLOSED -> closed++;
                }
            }
            if (st != null && st.isActiveForSla()) {
                boolean isBreached = Boolean.TRUE.equals(t.getSlaBreached())
                        || (t.getSlaDeadline() != null && now.isAfter(t.getSlaDeadline()));
                if (isBreached) {
                    breached++;
                } else if (t.getSlaDeadline() != null && now.plusMinutes(SLA_WARNING_MINUTES).isAfter(t.getSlaDeadline())) {
                    warning++;
                }
            }
            if (t.getCreateTime() != null && !t.getCreateTime().isBefore(todayStart)) {
                todayCreated++;
            }
            if (t.getResolvedAt() != null && !t.getResolvedAt().isBefore(todayStart)) {
                todayResolved++;
            }
        }

        return CsTicketStatsResp.builder()
                .totalCount(all.size())
                .openCount(open)
                .assignedCount(assigned)
                .inProgressCount(inProgress)
                .pendingCustomerCount(pendingCustomer)
                .resolvedCount(resolved)
                .closedCount(closed)
                .slaBreachedCount(breached)
                .slaWarningCount(warning)
                .todayCreatedCount(todayCreated)
                .todayResolvedCount(todayResolved)
                .build();
    }

    /**
     * 指派工单给指定坐席/运营人员（OPEN 自动流转为 ASSIGNED 并回推买家）。
     */
    @Transactional(rollbackFor = Exception.class)
    public CsTicketDetailResp assignTicket(User operator, String ticketUuid, CsTicketAssignReq req) {
        if (req == null || StringUtils.isBlank(req.getAssigneeUuid())) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "请选择要指派的处理人");
        }
        CsTicket ticket = requireActiveTicketByUuid(ticketUuid);
        if (CsTicketStatusEnum.CLOSED.getValue().equals(ticket.getStatus())) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "已关闭工单无法重新指派");
        }

        AssigneeInfo target = resolveAssignee(req.getAssigneeUuid(), null);
        if (target == null) {
            throw new BaseException(ErrorEnum.A_DATA_NOT_FOUND.getCode(), "目标处理人不存在: " + req.getAssigneeUuid());
        }

        String fromStatus = ticket.getStatus();
        String toStatus = CsTicketStatusEnum.OPEN.getValue().equals(fromStatus)
                ? CsTicketStatusEnum.ASSIGNED.getValue()
                : fromStatus;

        ticket.setAssigneeId(target.userId);
        ticket.setAssigneeUuid(target.userUuid);
        ticket.setAssigneeName(target.displayName);
        ticket.setStatus(toStatus);
        baseMapper.updateById(ticket);

        String opName = resolveOperatorDisplayName(operator);
        String logContent = StringUtils.isNotBlank(req.getRemark())
                ? String.format("已将工单指派给「%s」，备注：%s", target.displayName, req.getRemark().trim())
                : String.format("已将工单指派给「%s」跟进处理。", target.displayName);
        insertLog(ticket, "AGENT", operator.getId(), StringUtils.defaultString(operator.getUuid()), opName,
                "ASSIGNED", fromStatus, toStatus, logContent, List.of());

        pushTicketCardAndEvent(ticket, findLinkedSession(ticket), "TICKET_STATUS_UPDATED",
                String.format("工单 %s 已分配给专席「%s」处理，我们将按 SLA 尽快跟进。", ticket.getTicketNo(), target.displayName),
                true);
        return buildDetailResp(ticket);
    }

    /**
     * 更新工单流转状态（严格校验状态机并实时回推买家消息卡片）。
     */
    @Transactional(rollbackFor = Exception.class)
    public CsTicketDetailResp updateTicketStatus(User operator, String ticketUuid, CsTicketUpdateStatusReq req) {
        if (req == null || StringUtils.isBlank(req.getStatus())) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "目标状态不能为空");
        }
        CsTicket ticket = requireActiveTicketByUuid(ticketUuid);
        CsTicketStatusEnum current = CsTicketStatusEnum.fromValue(ticket.getStatus());
        CsTicketStatusEnum target = CsTicketStatusEnum.fromValue(req.getStatus());
        if (current == null || target == null) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "非法工单状态: " + req.getStatus());
        }
        if (!current.canTransitionTo(target)) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(),
                    String.format("工单不允许从「%s」直接流转至「%s」", current.getLabel(), target.getLabel()));
        }

        LocalDateTime now = LocalDateTime.now();
        ticket.setStatus(target.getValue());
        if (StringUtils.isNotBlank(req.getResolution())) {
            ticket.setResolution(req.getResolution().trim());
        }
        if (target == CsTicketStatusEnum.RESOLVED) {
            ticket.setResolvedAt(now);
            if (StringUtils.isBlank(ticket.getResolution()) && StringUtils.isNotBlank(req.getRemark())) {
                ticket.setResolution(req.getRemark().trim());
            }
        } else if (target == CsTicketStatusEnum.CLOSED) {
            ticket.setClosedAt(now);
            if (ticket.getResolvedAt() == null) {
                ticket.setResolvedAt(now);
            }
        }
        if ((ticket.getAssigneeId() == null || ticket.getAssigneeId() <= 0) && operator != null) {
            ticket.setAssigneeId(operator.getId());
            ticket.setAssigneeUuid(StringUtils.defaultString(operator.getUuid()));
            ticket.setAssigneeName(resolveOperatorDisplayName(operator));
        }

        List<String> attachments = sanitizeAttachments(req.getAttachments());
        if (!attachments.isEmpty()) {
            List<String> merged = mergeAttachments(parseJsonStringList(ticket.getAttachments()), attachments);
            ticket.setAttachments(toArrayNode(merged));
        }
        baseMapper.updateById(ticket);

        String opName = resolveOperatorDisplayName(operator);
        String action = target == CsTicketStatusEnum.RESOLVED ? "RESOLVED"
                : target == CsTicketStatusEnum.CLOSED ? "CLOSED" : "STATUS_CHANGED";
        String detailText = StringUtils.isNotBlank(req.getRemark())
                ? req.getRemark().trim()
                : (StringUtils.isNotBlank(req.getResolution())
                ? req.getResolution().trim()
                : String.format("状态由「%s」变更为「%s」", current.getLabel(), target.getLabel()));

        insertLog(ticket, "AGENT", operator != null ? operator.getId() : 0L,
                operator != null ? StringUtils.defaultString(operator.getUuid()) : "", opName,
                action, current.getValue(), target.getValue(), detailText, attachments);

        String buyerNotice = switch (target) {
            case IN_PROGRESS -> String.format("工单 %s 正在加急处理中：%s", ticket.getTicketNo(), detailText);
            case PENDING_CUSTOMER -> String.format("工单 %s 需要您补充确认信息：%s（您可在「我的工单」中直接回复）", ticket.getTicketNo(), detailText);
            case RESOLVED -> String.format("工单 %s 已处理完成！处理结论：%s", ticket.getTicketNo(),
                    StringUtils.defaultIfBlank(ticket.getResolution(), detailText));
            case CLOSED -> String.format("工单 %s 已办结关闭。%s", ticket.getTicketNo(),
                    StringUtils.isNotBlank(ticket.getResolution()) ? "处理方案：" + ticket.getResolution() : "");
            default -> String.format("工单 %s 状态已更新为「%s」：%s", ticket.getTicketNo(), target.getLabel(), detailText);
        };

        pushTicketCardAndEvent(ticket, findLinkedSession(ticket), "TICKET_STATUS_UPDATED", buyerNotice, true);
        return buildDetailResp(ticket);
    }

    /**
     * 坐席/运营在工单详情中追加回复进展并同步回推买家。
     */
    @Transactional(rollbackFor = Exception.class)
    public CsTicketDetailResp agentReplyTicket(User operator, String ticketUuid, CsTicketReplyReq req) {
        if (req == null || StringUtils.isBlank(req.getContent())) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "回复内容不能为空");
        }
        CsTicket ticket = requireActiveTicketByUuid(ticketUuid);
        if (CsTicketStatusEnum.CLOSED.getValue().equals(ticket.getStatus())) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "已关闭工单无法追加回复");
        }
        List<String> attachments = sanitizeAttachments(req.getAttachments());
        if (!attachments.isEmpty()) {
            List<String> merged = mergeAttachments(parseJsonStringList(ticket.getAttachments()), attachments);
            ticket.setAttachments(toArrayNode(merged));
            baseMapper.updateById(ticket);
        }

        String opName = resolveOperatorDisplayName(operator);
        insertLog(ticket, "AGENT", operator.getId(), StringUtils.defaultString(operator.getUuid()), opName,
                "AGENT_REPLY", ticket.getStatus(), ticket.getStatus(), req.getContent().trim(), attachments);

        pushTicketCardAndEvent(ticket, findLinkedSession(ticket), "TICKET_STATUS_UPDATED",
                String.format("工单 %s 新进展（%s）：%s", ticket.getTicketNo(), opName, req.getContent().trim()),
                true);
        return buildDetailResp(ticket);
    }

    /**
     * 定时 SLA 超时与临期巡检（由 {@code Jobs.inspectCsTicketSla} 每分钟触发，也可由管理端手动触发）。
     */
    @Transactional(rollbackFor = Exception.class)
    public int inspectSlaTimeouts() {
        LocalDateTime now = LocalDateTime.now();
        List<CsTicket> activeTickets = baseMapper.selectList(new LambdaQueryWrapper<CsTicket>()
                .in(CsTicket::getStatus, ACTIVE_SLA_STATUSES)
                .isNotNull(CsTicket::getSlaDeadline)
                .eq(CsTicket::getIsDeleted, false));
        int alertedCount = 0;

        for (CsTicket ticket : activeTickets) {
            if (ticket.getSlaDeadline() == null) {
                continue;
            }
            if (now.isAfter(ticket.getSlaDeadline()) && !Boolean.TRUE.equals(ticket.getSlaBreached())) {
                ticket.setSlaBreached(true);
                ticket.setSlaWarnedAt(now);
                baseMapper.updateById(ticket);

                String msg = String.format("SLA 超时告警：工单 %s（%s）已超过约定截止时间 %s，请立即优先处理！",
                        ticket.getTicketNo(), ticket.getPriority(), formatTime(ticket.getSlaDeadline()));
                insertLog(ticket, "SYSTEM", 0L, "", "SLA 巡检引擎",
                        "SLA_BREACHED", ticket.getStatus(), ticket.getStatus(), msg, List.of());
                emitSlaAlert(ticket, "SLA_BREACHED", msg);
                alertedCount++;
            } else if (!Boolean.TRUE.equals(ticket.getSlaBreached())
                    && ticket.getSlaWarnedAt() == null
                    && now.plusMinutes(SLA_WARNING_MINUTES).isAfter(ticket.getSlaDeadline())) {
                long remainMin = Math.max(1L, Duration.between(now, ticket.getSlaDeadline()).toMinutes());
                ticket.setSlaWarnedAt(now);
                baseMapper.updateById(ticket);

                String msg = String.format("SLA 临期预警：工单 %s（%s）距离 SLA 截止仅剩约 %d 分钟，请尽快跟进。",
                        ticket.getTicketNo(), ticket.getPriority(), remainMin);
                insertLog(ticket, "SYSTEM", 0L, "", "SLA 巡检引擎",
                        "SLA_WARNING", ticket.getStatus(), ticket.getStatus(), msg, List.of());
                emitSlaAlert(ticket, "SLA_WARNING", msg);
                alertedCount++;
            }
        }
        return alertedCount;
    }

    /**
     * 查询可指派的客服人员列表（ADMIN / OPERATOR / AGENT）。
     */
    public List<CsTicketAssigneeResp> listAvailableAssignees() {
        List<User> staff = userService != null
                ? userService.lambdaQuery()
                .in(User::getRole, List.of(UserRoleEnum.ADMIN.getValue(), UserRoleEnum.OPERATOR.getValue(), UserRoleEnum.AGENT.getValue()))
                .eq(User::getIsDeleted, false)
                .list()
                : List.of();
        Map<Long, CsAgentProfile> profileMap = new HashMap<>();
        if (csAgentProfileService != null) {
            for (CsAgentProfile p : csAgentProfileService.lambdaQuery().eq(CsAgentProfile::getIsDeleted, false).list()) {
                profileMap.put(p.getUserId(), p);
            }
        }
        List<CsTicketAssigneeResp> res = new ArrayList<>();
        for (User u : staff) {
            CsAgentProfile p = profileMap.get(u.getId());
            res.add(CsTicketAssigneeResp.builder()
                    .userUuid(StringUtils.defaultString(u.getUuid()))
                    .displayName(p != null && StringUtils.isNotBlank(p.getDisplayName()) ? p.getDisplayName() : u.getName())
                    .role(u.resolveRole().getValue())
                    .workStatus(p != null ? p.getWorkStatus() : "OFFLINE")
                    .build());
        }
        return res;
    }

    public CsTicketResp toResp(CsTicket t, String customerNicknameOverride) {
        if (t == null) {
            return null;
        }
        CsTicketStatusEnum statusEnum = CsTicketStatusEnum.fromValue(t.getStatus());
        CsTicketCategoryEnum catEnum = CsTicketCategoryEnum.fromValueOrDefault(t.getCategory(), CsTicketCategoryEnum.OTHER);
        CsTicketSourceEnum srcEnum = CsTicketSourceEnum.fromValueOrDefault(t.getSource(), CsTicketSourceEnum.CUSTOMER_OFFLINE);
        LocalDateTime now = LocalDateTime.now();
        boolean active = statusEnum != null && statusEnum.isActiveForSla();
        long remainMin = 0L;
        boolean slaBreached = Boolean.TRUE.equals(t.getSlaBreached());
        boolean slaWarning = false;
        if (t.getSlaDeadline() != null) {
            remainMin = Duration.between(now, t.getSlaDeadline()).toMinutes();
            if (active && remainMin < 0) {
                slaBreached = true;
            } else if (active && remainMin <= SLA_WARNING_MINUTES) {
                slaWarning = true;
            }
        }

        return CsTicketResp.builder()
                .uuid(t.getUuid())
                .ticketNo(t.getTicketNo())
                .sessionUuid(StringUtils.defaultString(t.getSessionUuid()))
                .customerUuid(StringUtils.defaultString(t.getCustomerUuid()))
                .customerNickname(StringUtils.defaultString(customerNicknameOverride))
                .buyerId(StringUtils.defaultString(t.getBuyerId()))
                .orderNo(StringUtils.defaultString(t.getOrderNo()))
                .afterSaleNo(StringUtils.defaultString(t.getAfterSaleNo()))
                .source(srcEnum.getValue())
                .sourceLabel(srcEnum.getLabel())
                .category(catEnum.getValue())
                .categoryLabel(catEnum.getLabel())
                .priority(StringUtils.defaultString(t.getPriority()))
                .status(statusEnum != null ? statusEnum.getValue() : t.getStatus())
                .statusLabel(statusEnum != null ? statusEnum.getLabel() : t.getStatus())
                .title(StringUtils.defaultString(t.getTitle()))
                .description(StringUtils.defaultString(t.getDescription()))
                .attachments(parseJsonStringList(t.getAttachments()))
                .assigneeUuid(StringUtils.defaultString(t.getAssigneeUuid()))
                .assigneeName(StringUtils.defaultString(t.getAssigneeName()))
                .slaDeadline(t.getSlaDeadline())
                .slaBreached(slaBreached)
                .slaWarning(slaWarning)
                .slaRemainingMinutes(remainMin)
                .slaWarnedAt(t.getSlaWarnedAt())
                .resolution(StringUtils.defaultString(t.getResolution()))
                .resolvedAt(t.getResolvedAt())
                .closedAt(t.getClosedAt())
                .createTime(t.getCreateTime())
                .updateTime(t.getUpdateTime())
                .build();
    }

    private CsTicket buildBaseTicket(CsSession session,
                                     Long customerId,
                                     String customerUuid,
                                     String buyerId,
                                     String orderNo,
                                     String afterSaleNo,
                                     CsTicketSourceEnum source,
                                     CsTicketCategoryEnum category,
                                     CsTicketPriorityEnum priority,
                                     CsTicketStatusEnum status,
                                     String title,
                                     String description,
                                     List<String> attachments,
                                     AssigneeInfo assignee) {
        LocalDateTime now = LocalDateTime.now();
        String shortRand = UuidUtil.createShort().substring(0, 4).toUpperCase();
        String ticketNo = "TKT" + now.format(TICKET_NO_FMT) + shortRand;

        CsTicket ticket = new CsTicket();
        ticket.setUuid(UuidUtil.createShort());
        ticket.setTicketNo(ticketNo);
        ticket.setSessionId(session != null && session.getId() != null ? session.getId() : 0L);
        ticket.setSessionUuid(session != null ? StringUtils.defaultString(session.getUuid()) : "");
        ticket.setCustomerId(customerId != null ? customerId : 0L);
        ticket.setCustomerUuid(StringUtils.defaultString(customerUuid));
        ticket.setBuyerId(StringUtils.defaultString(buyerId));
        ticket.setOrderNo(StringUtils.defaultString(orderNo));
        ticket.setAfterSaleNo(StringUtils.defaultString(afterSaleNo));
        ticket.setSource(source.getValue());
        ticket.setCategory(category.getValue());
        ticket.setPriority(priority.getValue());
        ticket.setStatus(status.getValue());
        ticket.setTitle(title);
        ticket.setDescription(description);
        ticket.setAttachments(toArrayNode(attachments));
        if (assignee != null) {
            ticket.setAssigneeId(assignee.userId);
            ticket.setAssigneeUuid(assignee.userUuid);
            ticket.setAssigneeName(assignee.displayName);
        } else {
            ticket.setAssigneeId(0L);
            ticket.setAssigneeUuid("");
            ticket.setAssigneeName("");
        }
        ticket.setSlaDeadline(now.plusHours(priority.getSlaHours()));
        ticket.setSlaBreached(false);
        ticket.setResolution("");
        return ticket;
    }

    private CsTicketDetailResp buildDetailResp(CsTicket ticket) {
        String customerNick = "";
        if (csCustomerService != null && StringUtils.isNotBlank(ticket.getCustomerUuid())) {
            CsCustomer c = csCustomerService.findActiveByUuid(ticket.getCustomerUuid());
            if (c != null) {
                customerNick = StringUtils.defaultString(c.getNickname());
            }
        }
        List<CsTicketLog> logs = csTicketLogMapper.selectList(new LambdaQueryWrapper<CsTicketLog>()
                .eq(CsTicketLog::getTicketId, ticket.getId())
                .eq(CsTicketLog::getIsDeleted, false)
                .orderByAsc(CsTicketLog::getId));
        List<CsTicketLogResp> logResps = logs.stream()
                .map(l -> CsTicketLogResp.builder()
                        .uuid(l.getUuid())
                        .ticketUuid(l.getTicketUuid())
                        .operatorType(l.getOperatorType())
                        .operatorUuid(StringUtils.defaultString(l.getOperatorUuid()))
                        .operatorName(StringUtils.defaultString(l.getOperatorName()))
                        .action(l.getAction())
                        .fromStatus(StringUtils.defaultString(l.getFromStatus()))
                        .toStatus(StringUtils.defaultString(l.getToStatus()))
                        .content(StringUtils.defaultString(l.getContent()))
                        .attachments(parseJsonStringList(l.getAttachments()))
                        .createTime(l.getCreateTime())
                        .build())
                .toList();

        CsTicketStatusEnum current = CsTicketStatusEnum.fromValue(ticket.getStatus());
        List<String> allowed = current == null
                ? List.of()
                : Arrays.stream(CsTicketStatusEnum.values())
                .filter(current::canTransitionTo)
                .map(CsTicketStatusEnum::getValue)
                .toList();

        return CsTicketDetailResp.builder()
                .ticket(toResp(ticket, customerNick))
                .logs(logResps)
                .allowedNextStatuses(allowed)
                .build();
    }

    private Page<CsTicketResp> toRespPage(Page<CsTicket> page) {
        Map<String, String> nickMap = new HashMap<>();
        if (csCustomerService != null && page.getRecords() != null && !page.getRecords().isEmpty()) {
            Set<String> cUuids = page.getRecords().stream()
                    .map(CsTicket::getCustomerUuid)
                    .filter(StringUtils::isNotBlank)
                    .collect(Collectors.toSet());
            if (!cUuids.isEmpty()) {
                List<CsCustomer> customers = csCustomerService.lambdaQuery()
                        .in(CsCustomer::getUuid, cUuids)
                        .eq(CsCustomer::getIsDeleted, false)
                        .list();
                for (CsCustomer c : customers) {
                    nickMap.put(c.getUuid(), StringUtils.defaultString(c.getNickname()));
                }
            }
        }
        Page<CsTicketResp> resp = new Page<>(page.getCurrent(), page.getSize(), page.getTotal());
        List<CsTicketResp> records = page.getRecords() == null
                ? List.of()
                : page.getRecords().stream()
                .map(t -> toResp(t, nickMap.getOrDefault(t.getCustomerUuid(), "")))
                .toList();
        resp.setRecords(records);
        return resp;
    }

    private void insertLog(CsTicket ticket,
                           String operatorType,
                           Long operatorId,
                           String operatorUuid,
                           String operatorName,
                           String action,
                           String fromStatus,
                           String toStatus,
                           String content,
                           List<String> attachments) {
        CsTicketLog logRow = new CsTicketLog();
        logRow.setUuid(UuidUtil.createShort());
        logRow.setTicketId(ticket.getId());
        logRow.setTicketUuid(ticket.getUuid());
        logRow.setOperatorType(operatorType);
        logRow.setOperatorId(operatorId != null ? operatorId : 0L);
        logRow.setOperatorUuid(StringUtils.defaultString(operatorUuid));
        logRow.setOperatorName(StringUtils.defaultString(operatorName));
        logRow.setAction(action);
        logRow.setFromStatus(StringUtils.defaultString(fromStatus));
        logRow.setToStatus(StringUtils.defaultString(toStatus));
        logRow.setContent(StringUtils.defaultString(content));
        logRow.setAttachments(toArrayNode(attachments));
        csTicketLogMapper.insert(logRow);
    }

    /**
     * 工单创建或状态变更时：持久化 SYSTEM_EVENT 消息卡片到关联会话，并通过 WebSocket 实时推送买家与坐席。
     */
    private CsMessageResp pushTicketCardAndEvent(CsTicket ticket,
                                                 CsSession linkedSession,
                                                 String eventType,
                                                 String messageText,
                                                 boolean notifyAssignedAgent) {
        CsTicketResp ticketResp = toResp(ticket, null);
        CsTicketStatusEnum statusEnum = CsTicketStatusEnum.fromValue(ticket.getStatus());

        ObjectNode cardData = JsonUtil.createObjectNode();
        cardData.put("ticketUuid", ticket.getUuid());
        cardData.put("ticketNo", ticket.getTicketNo());
        cardData.put("status", ticket.getStatus());
        cardData.put("statusLabel", statusEnum != null ? statusEnum.getLabel() : ticket.getStatus());
        cardData.put("priority", ticket.getPriority());
        cardData.put("category", ticket.getCategory());
        cardData.put("source", ticket.getSource());
        cardData.put("title", ticket.getTitle());
        cardData.put("orderNo", StringUtils.defaultString(ticket.getOrderNo()));
        cardData.put("afterSaleNo", StringUtils.defaultString(ticket.getAfterSaleNo()));
        cardData.put("assigneeName", StringUtils.defaultString(ticket.getAssigneeName()));
        cardData.put("resolution", StringUtils.defaultString(ticket.getResolution()));
        cardData.put("slaDeadline", formatTime(ticket.getSlaDeadline()));
        cardData.put("slaBreached", Boolean.TRUE.equals(ticket.getSlaBreached()));

        CsMessageResp persistedMsg = null;
        if (linkedSession != null && csMessageMapper != null && csMessageService != null) {
            ObjectNode payload = CsCardPayloadBuilder.buildSystemEventCard(
                    eventType,
                    "工单进展 · " + ticket.getTicketNo() + " (" + (statusEnum != null ? statusEnum.getLabel() : ticket.getStatus()) + ")",
                    ticket.getCategory(),
                    linkedSession.getSkillGroup(),
                    false,
                    false,
                    null,
                    cardData
            );
            CsMessage msg = new CsMessage();
            msg.setUuid(UuidUtil.createShort());
            msg.setSessionId(linkedSession.getId());
            msg.setSessionUuid(linkedSession.getUuid());
            msg.setSenderType(CsSenderTypeEnum.SYSTEM.getValue());
            msg.setSenderId(0L);
            msg.setSenderUuid("");
            msg.setMsgType(CsMessageTypeEnum.SYSTEM_EVENT.getValue());
            msg.setContent(messageText);
            msg.setPayload(payload);
            msg.setRefSources(JsonUtil.createArrayNode());
            msg.setToolCalls(JsonUtil.createArrayNode());
            msg.setFeedback(CsMessageFeedbackEnum.NONE.getValue());
            msg.setIsHitKb(false);
            msg.setKbTopScore(BigDecimal.ZERO);
            csMessageMapper.insert(msg);
            persistedMsg = csMessageService.toResp(msg);
        }

        if (wsBroadcaster != null && StringUtils.isNotBlank(ticket.getCustomerUuid())) {
            String sessUuid = linkedSession != null ? linkedSession.getUuid() : StringUtils.defaultString(ticket.getSessionUuid());
            if (persistedMsg != null) {
                CsWsFrame msgFrame = CsWsFrame.of(CsWsEventType.MSG_NEW, sessUuid, Map.of("message", persistedMsg));
                wsBroadcaster.sendToCustomer(ticket.getCustomerUuid(), msgFrame);
                if (notifyAssignedAgent && linkedSession != null && StringUtils.isNotBlank(linkedSession.getAssignedAgentUuid())) {
                    wsBroadcaster.sendToAgent(linkedSession.getAssignedAgentUuid(), msgFrame);
                }
            }
            Map<String, Object> ticketEventData = new LinkedHashMap<>();
            ticketEventData.put("eventType", eventType);
            ticketEventData.put("message", messageText);
            ticketEventData.put("ticket", ticketResp);
            CsWsFrame ticketFrame = CsWsFrame.of(CsWsEventType.TICKET_UPDATED, sessUuid, ticketEventData);
            wsBroadcaster.sendToCustomer(ticket.getCustomerUuid(), ticketFrame);
            if (notifyAssignedAgent && StringUtils.isNotBlank(ticket.getAssigneeUuid())) {
                wsBroadcaster.sendToAgent(ticket.getAssigneeUuid(), ticketFrame);
            }
        }
        return persistedMsg;
    }

    private void emitSlaAlert(CsTicket ticket, String alertType, String message) {
        if (wsBroadcaster == null) {
            return;
        }
        Map<String, Object> alertData = new LinkedHashMap<>();
        alertData.put("alertType", alertType);
        alertData.put("message", message);
        alertData.put("ticket", toResp(ticket, null));
        CsWsFrame frame = CsWsFrame.of(CsWsEventType.TICKET_SLA_ALERT, ticket.getSessionUuid(), alertData);
        if (StringUtils.isNotBlank(ticket.getAssigneeUuid())) {
            wsBroadcaster.sendToAgent(ticket.getAssigneeUuid(), frame);
        }
        wsBroadcaster.broadcastToAllAgents(frame);
    }

    private void broadcastTicketToAllAgents(CsTicket ticket, String action) {
        if (wsBroadcaster == null) {
            return;
        }
        CsWsFrame frame = CsWsFrame.of(CsWsEventType.TICKET_UPDATED, ticket.getSessionUuid(),
                Map.of("action", action, "ticket", toResp(ticket, null)));
        wsBroadcaster.broadcastToAllAgents(frame);
    }

    private CsTicket requireActiveTicketByUuid(String ticketUuid) {
        if (StringUtils.isBlank(ticketUuid)) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "工单编号不能为空");
        }
        CsTicket ticket = baseMapper.selectOne(new LambdaQueryWrapper<CsTicket>()
                .eq(CsTicket::getUuid, ticketUuid.trim())
                .eq(CsTicket::getIsDeleted, false));
        if (ticket == null) {
            throw new BaseException(ErrorEnum.A_DATA_NOT_FOUND.getCode(), "工单不存在: " + ticketUuid);
        }
        return ticket;
    }

    private void verifyCustomerOwnership(CsTicket ticket, CsVisitorPrincipal visitor) {
        boolean ownedByCustomerId = Objects.equals(ticket.getCustomerId(), visitor.getCustomerId());
        boolean ownedByBuyerId = StringUtils.isNotBlank(visitor.getExternalBuyerId())
                && visitor.getExternalBuyerId().equals(ticket.getBuyerId());
        if (!ownedByCustomerId && !ownedByBuyerId) {
            throw new BaseException(ErrorEnum.A_USER_NOT_AUTH.getCode(), "无权查看或操作他人的工单");
        }
    }

    private CsSession findActiveSessionByUuid(String sessionUuid) {
        if (csSessionMapper == null || StringUtils.isBlank(sessionUuid)) {
            return null;
        }
        return csSessionMapper.selectOne(new LambdaQueryWrapper<CsSession>()
                .eq(CsSession::getUuid, sessionUuid.trim())
                .eq(CsSession::getIsDeleted, false));
    }

    private CsSession findLinkedSession(CsTicket ticket) {
        if (ticket == null || csSessionMapper == null) {
            return null;
        }
        if (StringUtils.isNotBlank(ticket.getSessionUuid())) {
            CsSession s = findActiveSessionByUuid(ticket.getSessionUuid());
            if (s != null) {
                return s;
            }
        }
        if (ticket.getCustomerId() != null && ticket.getCustomerId() > 0) {
            return csSessionMapper.selectOne(new LambdaQueryWrapper<CsSession>()
                    .eq(CsSession::getCustomerId, ticket.getCustomerId())
                    .eq(CsSession::getIsDeleted, false)
                    .orderByDesc(CsSession::getLastMessageTime)
                    .orderByDesc(CsSession::getId)
                    .last("limit 1"));
        }
        return null;
    }

    private List<String> collectSessionImages(Long sessionId) {
        if (csMessageMapper == null || sessionId == null || sessionId <= 0) {
            return List.of();
        }
        List<CsMessage> recent = csMessageMapper.selectList(new LambdaQueryWrapper<CsMessage>()
                .eq(CsMessage::getSessionId, sessionId)
                .eq(CsMessage::getIsDeleted, false)
                .orderByDesc(CsMessage::getId)
                .last("limit 30"));
        Set<String> urls = new LinkedHashSet<>();
        for (CsMessage m : recent) {
            if (m.getPayload() == null) {
                continue;
            }
            JsonNode single = m.getPayload().get("imageUrl");
            if (single != null && !single.isNull() && StringUtils.isNotBlank(single.asText())) {
                urls.add(single.asText().trim());
            }
            JsonNode arr = m.getPayload().get("images");
            if (arr != null && arr.isArray()) {
                for (JsonNode n : arr) {
                    if (n != null && !n.isNull() && StringUtils.isNotBlank(n.asText())) {
                        urls.add(n.asText().trim());
                    }
                }
            }
        }
        return new ArrayList<>(urls);
    }

    private AssigneeInfo resolveAssignee(String targetUuid, User fallbackOperator) {
        if (StringUtils.isNotBlank(targetUuid)) {
            if (csAgentProfileService != null) {
                CsAgentProfile profile = csAgentProfileService.findByProfileUuidOrUserUuid(targetUuid.trim());
                if (profile != null) {
                    return new AssigneeInfo(profile.getUserId(), profile.getUserUuid(), profile.getDisplayName());
                }
            }
            if (userService != null) {
                User u = userService.lambdaQuery()
                        .eq(User::getUuid, targetUuid.trim())
                        .eq(User::getIsDeleted, false)
                        .one();
                if (u != null) {
                    return new AssigneeInfo(u.getId(), u.getUuid(), u.getName());
                }
            }
            return null;
        }
        if (fallbackOperator != null) {
            return new AssigneeInfo(fallbackOperator.getId(), StringUtils.defaultString(fallbackOperator.getUuid()),
                    resolveOperatorDisplayName(fallbackOperator));
        }
        return null;
    }

    private String resolveOperatorDisplayName(User user) {
        if (user == null) {
            return "系统";
        }
        if (csAgentProfileService != null && user.getId() != null) {
            CsAgentProfile profile = csAgentProfileService.findByUserId(user.getId());
            if (profile != null && StringUtils.isNotBlank(profile.getDisplayName())) {
                return profile.getDisplayName();
            }
        }
        return StringUtils.defaultIfBlank(user.getName(), user.getEmail());
    }

    private List<String> sanitizeAttachments(List<String> input) {
        if (input == null || input.isEmpty()) {
            return List.of();
        }
        Set<String> set = new LinkedHashSet<>();
        for (String item : input) {
            if (StringUtils.isNotBlank(item)) {
                set.add(item.trim());
            }
        }
        return new ArrayList<>(set);
    }

    private List<String> mergeAttachments(List<String> first, List<String> second) {
        Set<String> set = new LinkedHashSet<>();
        if (first != null) {
            first.stream().filter(StringUtils::isNotBlank).map(String::trim).forEach(set::add);
        }
        if (second != null) {
            second.stream().filter(StringUtils::isNotBlank).map(String::trim).forEach(set::add);
        }
        return new ArrayList<>(set);
    }

    private List<String> parseJsonStringList(JsonNode node) {
        if (node == null || !node.isArray()) {
            return Collections.emptyList();
        }
        List<String> list = new ArrayList<>();
        for (JsonNode n : node) {
            if (n != null && !n.isNull() && StringUtils.isNotBlank(n.asText())) {
                list.add(n.asText());
            }
        }
        return list;
    }

    private ArrayNode toArrayNode(List<String> items) {
        ArrayNode arr = JsonUtil.createArrayNode();
        if (items != null) {
            for (String item : items) {
                if (StringUtils.isNotBlank(item)) {
                    arr.add(item.trim());
                }
            }
        }
        return arr;
    }

    private String formatTime(LocalDateTime dt) {
        return dt == null ? "" : LocalDateTimeUtil.format(dt, LocalDateTimeUtil.PATTERN_DEFAULT);
    }

    private record AssigneeInfo(Long userId, String userUuid, String displayName) {
    }
}
