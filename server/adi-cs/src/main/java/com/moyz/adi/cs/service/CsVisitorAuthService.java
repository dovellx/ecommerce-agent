package com.moyz.adi.cs.service;

import com.moyz.adi.common.cosntant.RedisKeyConstant;
import com.moyz.adi.common.enums.ErrorEnum;
import com.moyz.adi.common.exception.BaseException;
import com.moyz.adi.common.util.JsonUtil;
import com.moyz.adi.common.util.UuidUtil;
import com.moyz.adi.cs.auth.CsVisitorContext;
import com.moyz.adi.cs.auth.CsVisitorPrincipal;
import com.moyz.adi.cs.dto.CsBindBuyerReq;
import com.moyz.adi.cs.dto.CsVisitorAuthReq;
import com.moyz.adi.cs.dto.CsVisitorResp;
import com.moyz.adi.cs.entity.CsCustomer;
import com.moyz.adi.cs.enums.CsCustomerChannelEnum;
import com.moyz.adi.cs.enums.CsVipLevelEnum;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.MessageFormat;
import java.time.Duration;
import java.time.LocalDateTime;

/**
 * C 端访客/买家免注册鉴权与演示买家身份绑定服务。
 * <p>
 * 使用独立 Redis Key 空间 {@code cs:visitor:token:{visitorToken}}，与后台员工 {@code user:token:{token}} 完全隔离。
 * </p>
 */
@Slf4j
@Service
public class CsVisitorAuthService {

    public static final Duration VISITOR_TOKEN_TTL = Duration.ofDays(7);

    @Resource
    private CsCustomerService csCustomerService;

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Transactional(rollbackFor = Exception.class)
    public CsVisitorResp issueOrResumeVisitor(CsVisitorAuthReq req) {
        CsCustomer existing = null;
        if (req != null && StringUtils.isNotBlank(req.getVisitorToken())) {
            existing = csCustomerService.findActiveByVisitorToken(req.getVisitorToken().trim());
        }

        if (existing != null) {
            existing.setLastActiveTime(LocalDateTime.now());
            if (StringUtils.isNotBlank(req.getExternalBuyerId())
                    && !req.getExternalBuyerId().trim().equals(existing.getExternalBuyerId())) {
                applyBuyerBinding(existing, req.getExternalBuyerId().trim(), req.getNickname(), null, null);
            }
            csCustomerService.updateById(existing);
            cachePrincipal(toPrincipal(existing));
            return csCustomerService.toResp(existing, true);
        }

        CsCustomer customer = new CsCustomer();
        customer.setUuid(UuidUtil.createShort());
        customer.setVisitorToken(UuidUtil.createToken());
        CsCustomerChannelEnum channel = resolveChannel(req != null ? req.getChannel() : null);
        customer.setChannel(channel.getValue());
        customer.setExternalBuyerId("");
        customer.setNickname(req != null && StringUtils.isNotBlank(req.getNickname())
                ? req.getNickname().trim()
                : "访客_" + customer.getUuid().substring(customer.getUuid().length() - 6));
        customer.setPhoneMasked("");
        customer.setVipLevel(CsVipLevelEnum.NORMAL.getValue());
        customer.setTags(JsonUtil.createArrayNode());
        customer.setLastActiveTime(LocalDateTime.now());

        if (req != null && StringUtils.isNotBlank(req.getExternalBuyerId())) {
            applyBuyerBinding(customer, req.getExternalBuyerId().trim(), req.getNickname(), null, null);
        }

        csCustomerService.save(customer);
        cachePrincipal(toPrincipal(customer));
        return csCustomerService.toResp(customer, true);
    }

    public CsVisitorPrincipal authenticate(String visitorToken) {
        if (StringUtils.isBlank(visitorToken)) {
            return null;
        }
        String token = visitorToken.trim();
        String key = buildRedisKey(token);
        String cachedJson = stringRedisTemplate.opsForValue().get(key);
        if (StringUtils.isNotBlank(cachedJson)) {
            CsVisitorPrincipal cached = JsonUtil.fromJson(cachedJson, CsVisitorPrincipal.class);
            if (cached != null && cached.getCustomerId() != null && StringUtils.isNotBlank(cached.getCustomerUuid())) {
                return cached;
            }
        }

        CsCustomer customer = csCustomerService.findActiveByVisitorToken(token);
        if (customer == null) {
            return null;
        }
        CsVisitorPrincipal principal = toPrincipal(customer);
        cachePrincipal(principal);
        return principal;
    }

    public CsVisitorResp getCurrentVisitorInfo() {
        CsVisitorPrincipal principal = CsVisitorContext.requireCurrentVisitor();
        CsCustomer customer = csCustomerService.findActiveByUuid(principal.getCustomerUuid());
        if (customer == null) {
            throw new BaseException(ErrorEnum.A_USER_NOT_AUTH.getCode(), "访客记录不存在或已失效");
        }
        return csCustomerService.toResp(customer, false);
    }

    @Transactional(rollbackFor = Exception.class)
    public CsVisitorResp bindExternalBuyer(CsBindBuyerReq req) {
        CsVisitorPrincipal current = CsVisitorContext.requireCurrentVisitor();
        CsCustomer customer = csCustomerService.findActiveByUuid(current.getCustomerUuid());
        if (customer == null) {
            throw new BaseException(ErrorEnum.A_USER_NOT_AUTH.getCode(), "访客记录不存在或已失效");
        }

        String buyerId = req != null ? StringUtils.trimToEmpty(req.getExternalBuyerId()) : "";
        if (StringUtils.isBlank(buyerId)) {
            // 解绑回归匿名访客模式
            customer.setExternalBuyerId("");
            customer.setPhoneMasked("");
            customer.setVipLevel(CsVipLevelEnum.NORMAL.getValue());
            customer.setTags(JsonUtil.createArrayNode());
            if (req != null && StringUtils.isNotBlank(req.getNickname())) {
                customer.setNickname(req.getNickname().trim());
            } else {
                customer.setNickname("访客_" + customer.getUuid().substring(customer.getUuid().length() - 6));
            }
        } else {
            applyBuyerBinding(
                    customer,
                    buyerId,
                    req != null ? req.getNickname() : null,
                    req != null ? req.getPhoneMasked() : null,
                    req != null ? req.getVipLevel() : null
            );
        }

        customer.setLastActiveTime(LocalDateTime.now());
        csCustomerService.updateById(customer);

        CsVisitorPrincipal refreshed = toPrincipal(customer);
        cachePrincipal(refreshed);
        CsVisitorContext.setCurrentVisitor(refreshed);
        return csCustomerService.toResp(customer, false);
    }

    private void applyBuyerBinding(CsCustomer target,
                                   String externalBuyerId,
                                   String nicknameOverride,
                                   String phoneOverride,
                                   String vipLevelOverride) {
        target.setExternalBuyerId(externalBuyerId);
        CsCustomer demoTemplate = csCustomerService.findDemoTemplateByExternalBuyerId(externalBuyerId);
        if (demoTemplate != null && !demoTemplate.getUuid().equals(target.getUuid())) {
            target.setNickname(StringUtils.defaultIfBlank(nicknameOverride, demoTemplate.getNickname()));
            target.setPhoneMasked(StringUtils.defaultIfBlank(phoneOverride, demoTemplate.getPhoneMasked()));
            target.setVipLevel(resolveVipLevel(vipLevelOverride, demoTemplate.getVipLevel()));
            target.setTags(demoTemplate.getTags() != null ? demoTemplate.getTags() : JsonUtil.createArrayNode());
        } else {
            if (StringUtils.isNotBlank(nicknameOverride)) {
                target.setNickname(nicknameOverride.trim());
            }
            if (phoneOverride != null) {
                target.setPhoneMasked(phoneOverride.trim());
            }
            if (StringUtils.isNotBlank(vipLevelOverride)) {
                target.setVipLevel(resolveVipLevel(vipLevelOverride, target.getVipLevel()));
            }
        }
    }

    private String resolveVipLevel(String raw, String fallback) {
        if (StringUtils.isBlank(raw)) {
            return StringUtils.defaultIfBlank(fallback, CsVipLevelEnum.NORMAL.getValue());
        }
        CsVipLevelEnum parsed = CsVipLevelEnum.fromValue(raw);
        if (parsed == null) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "无效的会员等级: " + raw);
        }
        return parsed.getValue();
    }

    private CsCustomerChannelEnum resolveChannel(String raw) {
        if (StringUtils.isBlank(raw)) {
            return CsCustomerChannelEnum.WEB;
        }
        CsCustomerChannelEnum parsed = CsCustomerChannelEnum.fromValue(raw);
        return parsed != null ? parsed : CsCustomerChannelEnum.WEB;
    }

    public static String buildRedisKey(String visitorToken) {
        return MessageFormat.format(RedisKeyConstant.CS_VISITOR_TOKEN, visitorToken);
    }

    private void cachePrincipal(CsVisitorPrincipal principal) {
        String key = buildRedisKey(principal.getVisitorToken());
        stringRedisTemplate.opsForValue().set(key, JsonUtil.toJson(principal), VISITOR_TOKEN_TTL);
    }

    public CsVisitorPrincipal toPrincipal(CsCustomer customer) {
        return CsVisitorPrincipal.builder()
                .customerId(customer.getId())
                .customerUuid(customer.getUuid())
                .visitorToken(customer.getVisitorToken())
                .externalBuyerId(customer.getExternalBuyerId())
                .nickname(customer.getNickname())
                .phoneMasked(customer.getPhoneMasked())
                .vipLevel(customer.getVipLevel())
                .channel(customer.getChannel())
                .build();
    }
}
