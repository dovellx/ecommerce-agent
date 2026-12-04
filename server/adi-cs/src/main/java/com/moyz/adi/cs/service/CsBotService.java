package com.moyz.adi.cs.service;

import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.moyz.adi.common.enums.ErrorEnum;
import com.moyz.adi.common.exception.BaseException;
import com.moyz.adi.cs.dto.CsBotPublicResp;
import com.moyz.adi.cs.entity.CsBot;
import com.moyz.adi.cs.mapper.CsBotMapper;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;

@Service
public class CsBotService extends ServiceImpl<CsBotMapper, CsBot> {

    public CsBot getDefaultEnabledBot() {
        CsBot bot = this.lambdaQuery()
                .eq(CsBot::getIsDeleted, false)
                .eq(CsBot::getIsEnable, true)
                .orderByDesc(CsBot::getIsDefault)
                .orderByAsc(CsBot::getId)
                .last("limit 1")
                .one();
        if (bot == null) {
            throw new BaseException(ErrorEnum.A_DATA_NOT_FOUND.getCode(), "未配置可用的默认客服机器人");
        }
        return bot;
    }

    public CsBot resolveBotForSession(String botUuid) {
        if (StringUtils.isBlank(botUuid)) {
            return getDefaultEnabledBot();
        }
        CsBot bot = this.lambdaQuery()
                .eq(CsBot::getUuid, botUuid.trim())
                .eq(CsBot::getIsDeleted, false)
                .eq(CsBot::getIsEnable, true)
                .one();
        if (bot == null) {
            throw new BaseException(ErrorEnum.A_DATA_NOT_FOUND.getCode(), "指定的客服机器人不存在或已禁用: " + botUuid);
        }
        return bot;
    }

    public CsBot findByUuid(String uuid) {
        if (StringUtils.isBlank(uuid)) {
            return null;
        }
        return this.lambdaQuery()
                .eq(CsBot::getUuid, uuid.trim())
                .eq(CsBot::getIsDeleted, false)
                .one();
    }

    public CsBotPublicResp toPublicResp(CsBot bot) {
        CsBotPublicResp resp = new CsBotPublicResp();
        resp.setUuid(bot.getUuid());
        resp.setName(bot.getName());
        resp.setAvatar(bot.getAvatar());
        resp.setWelcomeMessage(bot.getWelcomeMessage());
        resp.setQuickQuestions(parseStringArray(bot.getQuickQuestions()));
        return resp;
    }

    private List<String> parseStringArray(JsonNode node) {
        List<String> list = new ArrayList<>();
        if (node != null && node.isArray()) {
            for (JsonNode item : node) {
                if (item != null && !item.isNull()) {
                    list.add(item.asText());
                }
            }
        }
        return list;
    }
}
