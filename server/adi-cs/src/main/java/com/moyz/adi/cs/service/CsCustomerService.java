package com.moyz.adi.cs.service;

import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.moyz.adi.cs.dto.CsDemoBuyerResp;
import com.moyz.adi.cs.dto.CsVisitorResp;
import com.moyz.adi.cs.entity.CsCustomer;
import com.moyz.adi.cs.mapper.CsCustomerMapper;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class CsCustomerService extends ServiceImpl<CsCustomerMapper, CsCustomer> {

    private static final Map<String, String> DEMO_SCENARIO_HINTS = Map.of(
            "BUYER_1001", "普通买家：含待付款、顺丰派送中、7天内可退货台灯、生鲜车厘子（不支持7天无理由）",
            "BUYER_1002", "银卡买家：含已付款未发货（可改地址/催发货）、超7天签收卫衣、待审核售后单",
            "BUYER_1003", "金卡买家：含物流异常滞留件（咖啡机）、换货寄回中、已取消订单",
            "BUYER_1004", "黑卡VIP：含高价值(>500元)降噪耳机、已完成手机订单、冷链已通过赔付单"
    );

    public CsCustomer findActiveByVisitorToken(String visitorToken) {
        if (StringUtils.isBlank(visitorToken)) {
            return null;
        }
        return this.lambdaQuery()
                .eq(CsCustomer::getVisitorToken, visitorToken.trim())
                .eq(CsCustomer::getIsDeleted, false)
                .one();
    }

    public CsCustomer findActiveByUuid(String uuid) {
        if (StringUtils.isBlank(uuid)) {
            return null;
        }
        return this.lambdaQuery()
                .eq(CsCustomer::getUuid, uuid.trim())
                .eq(CsCustomer::getIsDeleted, false)
                .one();
    }

    public CsCustomer findDemoTemplateByExternalBuyerId(String externalBuyerId) {
        if (StringUtils.isBlank(externalBuyerId)) {
            return null;
        }
        return this.lambdaQuery()
                .eq(CsCustomer::getExternalBuyerId, externalBuyerId.trim())
                .eq(CsCustomer::getIsDeleted, false)
                .orderByAsc(CsCustomer::getId)
                .last("limit 1")
                .one();
    }

    public List<CsDemoBuyerResp> listDemoBuyers() {
        List<CsCustomer> rows = this.lambdaQuery()
                .ne(CsCustomer::getExternalBuyerId, "")
                .eq(CsCustomer::getIsDeleted, false)
                .orderByAsc(CsCustomer::getExternalBuyerId)
                .orderByAsc(CsCustomer::getId)
                .list();

        Map<String, CsDemoBuyerResp> deduped = new LinkedHashMap<>();
        for (CsCustomer row : rows) {
            String buyerId = row.getExternalBuyerId();
            if (StringUtils.isBlank(buyerId) || deduped.containsKey(buyerId)) {
                continue;
            }
            deduped.put(buyerId, CsDemoBuyerResp.builder()
                    .customerUuid(row.getUuid())
                    .externalBuyerId(buyerId)
                    .nickname(row.getNickname())
                    .phoneMasked(row.getPhoneMasked())
                    .vipLevel(row.getVipLevel())
                    .tags(parseTags(row.getTags()))
                    .scenarioHint(DEMO_SCENARIO_HINTS.getOrDefault(buyerId, "演示测试买家"))
                    .build());
        }
        return new ArrayList<>(deduped.values());
    }

    public CsVisitorResp toResp(CsCustomer entity, boolean includeToken) {
        CsVisitorResp resp = new CsVisitorResp();
        resp.setCustomerUuid(entity.getUuid());
        if (includeToken) {
            resp.setVisitorToken(entity.getVisitorToken());
        }
        resp.setExternalBuyerId(entity.getExternalBuyerId());
        resp.setNickname(entity.getNickname());
        resp.setPhoneMasked(entity.getPhoneMasked());
        resp.setVipLevel(entity.getVipLevel());
        resp.setChannel(entity.getChannel());
        resp.setTags(parseTags(entity.getTags()));
        resp.setLastActiveTime(entity.getLastActiveTime());
        return resp;
    }

    public List<String> parseTags(JsonNode node) {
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
