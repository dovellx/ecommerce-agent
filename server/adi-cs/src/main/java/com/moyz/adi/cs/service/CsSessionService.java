package com.moyz.adi.cs.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.moyz.adi.common.enums.ErrorEnum;
import com.moyz.adi.common.exception.BaseException;
import com.moyz.adi.common.util.UuidUtil;
import com.moyz.adi.cs.auth.CsVisitorContext;
import com.moyz.adi.cs.auth.CsVisitorPrincipal;
import com.moyz.adi.cs.dto.CsSessionCreateReq;
import com.moyz.adi.cs.dto.CsSessionCsatReq;
import com.moyz.adi.cs.dto.CsSessionResp;
import com.moyz.adi.cs.entity.CsBot;
import com.moyz.adi.cs.entity.CsSession;
import com.moyz.adi.cs.enums.CsSessionStatusEnum;
import com.moyz.adi.cs.enums.CsSkillGroupEnum;
import com.moyz.adi.cs.enums.CsVipLevelEnum;
import com.moyz.adi.cs.mapper.CsSessionMapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
public class CsSessionService extends ServiceImpl<CsSessionMapper, CsSession> {

    @Resource
    private CsBotService csBotService;

    @Resource
    private CsMessageService csMessageService;

    @org.springframework.context.annotation.Lazy
    @Resource
    private CsHandoffQueueService csHandoffQueueService;

    @Transactional(rollbackFor = Exception.class)
    public CsSessionResp createSessionForCurrentVisitor(CsSessionCreateReq req) {
        CsVisitorPrincipal visitor = CsVisitorContext.requireCurrentVisitor();
        CsBot bot = csBotService.resolveBotForSession(req != null ? req.getBotUuid() : null);

        CsSession session = new CsSession();
        session.setUuid(UuidUtil.createShort());
        session.setBotId(bot.getId());
        session.setBotUuid(bot.getUuid());
        session.setCustomerId(visitor.getCustomerId());
        session.setCustomerUuid(visitor.getCustomerUuid());
        session.setTitle(req != null ? StringUtils.trimToEmpty(req.getTitle()) : "");
        session.setStatus(CsSessionStatusEnum.AI_SERVING.getValue());
        session.setSkillGroup(CsVipLevelEnum.VIP.getValue().equalsIgnoreCase(visitor.getVipLevel())
                ? CsSkillGroupEnum.VIP.getValue()
                : CsSkillGroupEnum.GENERAL.getValue());
        session.setAssignedAgentId(0L);
        session.setAssignedAgentUuid("");
        session.setIntentCategory("");
        session.setSentimentScore(BigDecimal.ZERO);
        session.setContextProductUuid(req != null ? StringUtils.trimToEmpty(req.getContextProductUuid()) : "");
        session.setContextOrderNo(req != null ? StringUtils.trimToEmpty(req.getContextOrderNo()) : "");
        session.setAiSummary("");
        session.setHandoffReason("");
        session.setCsatComment("");
        session.setFirstResponseMs(0);
        session.setLastMessageTime(LocalDateTime.now());

        this.save(session);
        csMessageService.persistWelcomeMessage(session, bot);
        return toResp(session, bot.getName());
    }

    public Page<CsSessionResp> listMySessions(String statusFilter, int currentPage, int pageSize) {
        Long customerId = CsVisitorContext.requireCurrentCustomerId();
        int safePage = Math.max(1, currentPage);
        int safeSize = Math.min(50, Math.max(1, pageSize));

        LambdaQueryWrapper<CsSession> wrapper = new LambdaQueryWrapper<CsSession>()
                .eq(CsSession::getCustomerId, customerId)
                .eq(CsSession::getIsDeleted, false);
        if (StringUtils.isNotBlank(statusFilter)) {
            CsSessionStatusEnum status = CsSessionStatusEnum.fromValue(statusFilter);
            if (status != null) {
                wrapper.eq(CsSession::getStatus, status.getValue());
            }
        }
        wrapper.orderByDesc(CsSession::getLastMessageTime).orderByDesc(CsSession::getId);

        Page<CsSession> page = this.page(new Page<>(safePage, safeSize), wrapper);
        Map<String, String> botNames = resolveBotNames(page.getRecords());

        Page<CsSessionResp> resp = new Page<>(page.getCurrent(), page.getSize(), page.getTotal());
        resp.setRecords(page.getRecords().stream()
                .map(s -> toResp(s, botNames.getOrDefault(s.getBotUuid(), "")))
                .toList());
        return resp;
    }

    public CsSessionResp getMySessionDetail(String sessionUuid) {
        CsSession session = requireOwnedSession(sessionUuid);
        CsBot bot = csBotService.findByUuid(session.getBotUuid());
        return toResp(session, bot != null ? bot.getName() : "");
    }

    @Transactional(rollbackFor = Exception.class)
    public CsSessionResp closeMySession(String sessionUuid) {
        CsSession session = requireOwnedSession(sessionUuid);
        if (!CsSessionStatusEnum.CLOSED.getValue().equals(session.getStatus())) {
            if (csHandoffQueueService != null) {
                csHandoffQueueService.closeSession(session, "CUSTOMER", null);
            } else {
                session.setStatus(CsSessionStatusEnum.CLOSED.getValue());
                session.setClosedAt(LocalDateTime.now());
                this.updateById(session);
            }
        }
        CsBot bot = csBotService.findByUuid(session.getBotUuid());
        return toResp(session, bot != null ? bot.getName() : "");
    }

    @Transactional(rollbackFor = Exception.class)
    public CsSessionResp submitCsat(String sessionUuid, CsSessionCsatReq req) {
        CsSession session = requireOwnedSession(sessionUuid);
        if (req == null || req.getScore() == null || req.getScore() < 1 || req.getScore() > 5) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "满意度评分必须在 1~5 之间");
        }
        session.setCsatScore(req.getScore());
        session.setCsatComment(StringUtils.trimToEmpty(req.getComment()));
        this.updateById(session);
        CsBot bot = csBotService.findByUuid(session.getBotUuid());
        return toResp(session, bot != null ? bot.getName() : "");
    }

    public CsSession requireOwnedSession(String sessionUuid) {
        Long customerId = CsVisitorContext.requireCurrentCustomerId();
        if (StringUtils.isBlank(sessionUuid)) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "会话 UUID 不能为空");
        }
        CsSession session = this.lambdaQuery()
                .eq(CsSession::getUuid, sessionUuid.trim())
                .eq(CsSession::getIsDeleted, false)
                .one();
        if (session == null || !customerId.equals(session.getCustomerId())) {
            throw new BaseException(ErrorEnum.A_DATA_NOT_FOUND.getCode(), "会话不存在或无权访问: " + sessionUuid);
        }
        return session;
    }

    private Map<String, String> resolveBotNames(List<CsSession> sessions) {
        Map<String, String> names = new HashMap<>();
        List<String> botUuids = sessions.stream()
                .map(CsSession::getBotUuid)
                .filter(StringUtils::isNotBlank)
                .distinct()
                .toList();
        if (botUuids.isEmpty()) {
            return names;
        }
        csBotService.lambdaQuery()
                .in(CsBot::getUuid, botUuids)
                .eq(CsBot::getIsDeleted, false)
                .list()
                .forEach(bot -> names.put(bot.getUuid(), bot.getName()));
        return names;
    }

    public CsSessionResp toResp(CsSession entity, String botName) {
        CsSessionResp resp = new CsSessionResp();
        resp.setUuid(entity.getUuid());
        resp.setBotUuid(entity.getBotUuid());
        resp.setBotName(StringUtils.defaultString(botName));
        resp.setCustomerUuid(entity.getCustomerUuid());
        resp.setTitle(entity.getTitle());
        resp.setStatus(entity.getStatus());
        resp.setSkillGroup(entity.getSkillGroup());
        resp.setAssignedAgentUuid(entity.getAssignedAgentUuid());
        resp.setIntentCategory(entity.getIntentCategory());
        resp.setContextProductUuid(entity.getContextProductUuid());
        resp.setContextOrderNo(entity.getContextOrderNo());
        resp.setAiSummary(entity.getAiSummary());
        resp.setHandoffReason(entity.getHandoffReason());
        resp.setCsatScore(entity.getCsatScore());
        resp.setCsatComment(entity.getCsatComment());
        resp.setFirstResponseMs(entity.getFirstResponseMs());
        resp.setLastMessageTime(entity.getLastMessageTime());
        resp.setClosedAt(entity.getClosedAt());
        resp.setCreateTime(entity.getCreateTime());
        resp.setUpdateTime(entity.getUpdateTime());
        return resp;
    }
}
