package com.moyz.adi.cs.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.moyz.adi.common.memory.shortterm.ChatMemoryReplayProvider;
import com.moyz.adi.cs.entity.CsMessage;
import com.moyz.adi.cs.enums.CsSenderTypeEnum;
import com.moyz.adi.cs.mapper.CsMessageMapper;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.UserMessage;
import jakarta.annotation.Resource;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 短期记忆 Redis 未命中时的 {@code cs_message} 数据库回放提供者。
 * <p>
 * 自动注册为 Spring Bean 供 {@code RedisChatMemoryStore} 发现并按需回放最近 30 条对话消息。
 * </p>
 */
@Component
public class CsChatMemoryReplayProvider implements ChatMemoryReplayProvider {

    public static final int DEFAULT_REPLAY_LIMIT = 30;

    @Resource
    private CsMessageMapper csMessageMapper;

    @Override
    public List<ChatMessage> replay(String memoryId) {
        if (StringUtils.isBlank(memoryId)) {
            return List.of();
        }
        List<CsMessage> recent = csMessageMapper.selectList(new LambdaQueryWrapper<CsMessage>()
                .eq(CsMessage::getSessionUuid, memoryId.trim())
                .eq(CsMessage::getIsDeleted, false)
                .in(CsMessage::getSenderType,
                        CsSenderTypeEnum.CUSTOMER.getValue(),
                        CsSenderTypeEnum.AI.getValue(),
                        CsSenderTypeEnum.AGENT.getValue())
                .orderByDesc(CsMessage::getId)
                .last("limit " + DEFAULT_REPLAY_LIMIT));

        if (recent == null || recent.isEmpty()) {
            return List.of();
        }
        List<CsMessage> chronological = new ArrayList<>(recent);
        Collections.reverse(chronological);

        List<ChatMessage> messages = new ArrayList<>(chronological.size());
        for (CsMessage msg : chronological) {
            if (StringUtils.isBlank(msg.getContent())) {
                continue;
            }
            if (CsSenderTypeEnum.CUSTOMER.getValue().equals(msg.getSenderType())) {
                messages.add(UserMessage.from(msg.getContent()));
            } else if (CsSenderTypeEnum.AI.getValue().equals(msg.getSenderType())
                    || CsSenderTypeEnum.AGENT.getValue().equals(msg.getSenderType())) {
                messages.add(AiMessage.from(msg.getContent()));
            }
        }
        return messages;
    }
}
