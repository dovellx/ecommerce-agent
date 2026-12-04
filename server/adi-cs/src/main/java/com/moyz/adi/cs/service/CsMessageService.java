package com.moyz.adi.cs.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.moyz.adi.common.enums.ErrorEnum;
import com.moyz.adi.common.exception.BaseException;
import com.moyz.adi.common.memory.shortterm.RedisChatMemoryStore;
import com.moyz.adi.common.util.JsonUtil;
import com.moyz.adi.common.util.UuidUtil;
import com.moyz.adi.cs.auth.CsVisitorContext;
import com.moyz.adi.cs.auth.CsVisitorPrincipal;
import com.moyz.adi.cs.dto.CsMessageFeedbackReq;
import com.moyz.adi.cs.dto.CsMessageResp;
import com.moyz.adi.cs.dto.CsMessageSendReq;
import com.moyz.adi.cs.entity.CsBot;
import com.moyz.adi.cs.entity.CsMessage;
import com.moyz.adi.cs.entity.CsSession;
import com.moyz.adi.cs.enums.CsMessageFeedbackEnum;
import com.moyz.adi.cs.enums.CsMessageTypeEnum;
import com.moyz.adi.cs.enums.CsSenderTypeEnum;
import com.moyz.adi.cs.enums.CsSessionStatusEnum;
import com.moyz.adi.cs.mapper.CsMessageMapper;
import com.moyz.adi.cs.mapper.CsSessionMapper;
import dev.langchain4j.data.message.UserMessage;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Slf4j
@Service
public class CsMessageService extends ServiceImpl<CsMessageMapper, CsMessage> {

    @Resource
    private CsSessionMapper csSessionMapper;

    @Resource
    private RedisChatMemoryStore redisChatMemoryStore;

    public Page<CsMessageResp> listSessionMessagesForCurrentVisitor(String sessionUuid, int currentPage, int pageSize) {
        CsSession session = requireOwnedSession(sessionUuid);
        int safePage = Math.max(1, currentPage);
        int safeSize = Math.min(100, Math.max(1, pageSize));

        Page<CsMessage> page = this.page(new Page<>(safePage, safeSize), new LambdaQueryWrapper<CsMessage>()
                .eq(CsMessage::getSessionId, session.getId())
                .eq(CsMessage::getIsDeleted, false)
                .orderByAsc(CsMessage::getId));

        Page<CsMessageResp> resp = new Page<>(page.getCurrent(), page.getSize(), page.getTotal());
        resp.setRecords(page.getRecords().stream().map(this::toResp).toList());
        return resp;
    }

    @Transactional(rollbackFor = Exception.class)
    public CsMessageResp sendCustomerMessage(String sessionUuid, CsMessageSendReq req) {
        CsVisitorPrincipal visitor = CsVisitorContext.requireCurrentVisitor();
        CsSession session = requireOwnedSession(sessionUuid);
        if (CsSessionStatusEnum.CLOSED.getValue().equals(session.getStatus())) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "当前会话已结束，请新建会话后继续咨询");
        }
        if (req == null || StringUtils.isBlank(req.getContent())) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "消息内容不能为空");
        }
        CsMessageTypeEnum msgType = resolveMsgType(req.getMsgType());

        CsMessage msg = new CsMessage();
        msg.setUuid(UuidUtil.createShort());
        msg.setSessionId(session.getId());
        msg.setSessionUuid(session.getUuid());
        msg.setSenderType(CsSenderTypeEnum.CUSTOMER.getValue());
        msg.setSenderId(visitor.getCustomerId());
        msg.setSenderUuid(visitor.getCustomerUuid());
        msg.setMsgType(msgType.getValue());
        msg.setContent(req.getContent().trim());
        msg.setPayload(req.getPayload() != null ? req.getPayload() : JsonUtil.createObjectNode());
        msg.setRefSources(JsonUtil.createArrayNode());
        msg.setToolCalls(JsonUtil.createArrayNode());
        msg.setFeedback(CsMessageFeedbackEnum.NONE.getValue());
        msg.setIsHitKb(false);
        msg.setKbTopScore(BigDecimal.ZERO);
        this.save(msg);

        CsSession sessionPatch = new CsSession();
        sessionPatch.setId(session.getId());
        sessionPatch.setLastMessageTime(LocalDateTime.now());
        if (StringUtils.isBlank(session.getTitle())) {
            String preview = msg.getContent();
            sessionPatch.setTitle(preview.length() > 40 ? preview.substring(0, 40) + "..." : preview);
        }
        csSessionMapper.updateById(sessionPatch);

        if (msgType == CsMessageTypeEnum.TEXT && redisChatMemoryStore != null) {
            try {
                redisChatMemoryStore.appendMessage(session.getUuid(), UserMessage.from(msg.getContent()));
            } catch (Exception e) {
                log.warn("Failed to append customer message to short-term Redis memory, sessionUuid:{}", session.getUuid(), e);
            }
        }
        return toResp(msg);
    }

    @Transactional(rollbackFor = Exception.class)
    public CsMessage persistWelcomeMessage(CsSession session, CsBot bot) {
        if (session == null || bot == null || StringUtils.isBlank(bot.getWelcomeMessage())) {
            return null;
        }
        CsMessage msg = new CsMessage();
        msg.setUuid(UuidUtil.createShort());
        msg.setSessionId(session.getId());
        msg.setSessionUuid(session.getUuid());
        msg.setSenderType(CsSenderTypeEnum.AI.getValue());
        msg.setSenderId(0L);
        msg.setSenderUuid(bot.getUuid());
        msg.setMsgType(CsMessageTypeEnum.TEXT.getValue());
        msg.setContent(bot.getWelcomeMessage());
        msg.setPayload(JsonUtil.createObjectNode());
        msg.setRefSources(JsonUtil.createArrayNode());
        msg.setToolCalls(JsonUtil.createArrayNode());
        msg.setFeedback(CsMessageFeedbackEnum.NONE.getValue());
        msg.setIsHitKb(false);
        msg.setKbTopScore(BigDecimal.ZERO);
        this.save(msg);
        return msg;
    }

    @Transactional(rollbackFor = Exception.class)
    public CsMessageResp submitFeedback(String sessionUuid, String messageUuid, CsMessageFeedbackReq req) {
        CsSession session = requireOwnedSession(sessionUuid);
        if (req == null || StringUtils.isBlank(req.getFeedback())) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "评价类型不能为空");
        }
        CsMessageFeedbackEnum feedback = CsMessageFeedbackEnum.fromValue(req.getFeedback());
        if (feedback == null) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "无效的评价类型: " + req.getFeedback());
        }

        CsMessage msg = this.lambdaQuery()
                .eq(CsMessage::getUuid, messageUuid)
                .eq(CsMessage::getSessionId, session.getId())
                .eq(CsMessage::getIsDeleted, false)
                .one();
        if (msg == null) {
            throw new BaseException(ErrorEnum.A_DATA_NOT_FOUND.getCode(), "消息不存在: " + messageUuid);
        }
        msg.setFeedback(feedback.getValue());
        this.updateById(msg);
        return toResp(msg);
    }

    private CsSession requireOwnedSession(String sessionUuid) {
        Long customerId = CsVisitorContext.requireCurrentCustomerId();
        if (StringUtils.isBlank(sessionUuid)) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "会话 UUID 不能为空");
        }
        CsSession session = csSessionMapper.selectOne(new LambdaQueryWrapper<CsSession>()
                .eq(CsSession::getUuid, sessionUuid.trim())
                .eq(CsSession::getIsDeleted, false));
        if (session == null || !customerId.equals(session.getCustomerId())) {
            throw new BaseException(ErrorEnum.A_DATA_NOT_FOUND.getCode(), "会话不存在或无权访问: " + sessionUuid);
        }
        return session;
    }

    private CsMessageTypeEnum resolveMsgType(String raw) {
        if (StringUtils.isBlank(raw)) {
            return CsMessageTypeEnum.TEXT;
        }
        CsMessageTypeEnum parsed = CsMessageTypeEnum.fromValue(raw);
        if (parsed == null) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "不支持的消息类型: " + raw);
        }
        return parsed;
    }

    public CsMessageResp toResp(CsMessage entity) {
        CsMessageResp resp = new CsMessageResp();
        resp.setUuid(entity.getUuid());
        resp.setSessionUuid(entity.getSessionUuid());
        resp.setSenderType(entity.getSenderType());
        resp.setSenderUuid(entity.getSenderUuid());
        resp.setMsgType(entity.getMsgType());
        resp.setContent(entity.getContent());
        resp.setPayload(entity.getPayload());
        resp.setRefSources(entity.getRefSources());
        resp.setToolCalls(entity.getToolCalls());
        resp.setFeedback(entity.getFeedback());
        resp.setIsHitKb(entity.getIsHitKb());
        resp.setKbTopScore(entity.getKbTopScore());
        resp.setCreateTime(entity.getCreateTime());
        return resp;
    }
}
