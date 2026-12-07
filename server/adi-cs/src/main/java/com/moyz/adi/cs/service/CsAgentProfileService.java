package com.moyz.adi.cs.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.moyz.adi.common.cosntant.RedisKeyConstant;
import com.moyz.adi.common.entity.User;
import com.moyz.adi.common.enums.ErrorEnum;
import com.moyz.adi.common.exception.BaseException;
import com.moyz.adi.common.util.JsonUtil;
import com.moyz.adi.common.util.UuidUtil;
import com.moyz.adi.cs.dto.CsAgentProfileResp;
import com.moyz.adi.cs.dto.CsAgentStatusReq;
import com.moyz.adi.cs.entity.CsAgentProfile;
import com.moyz.adi.cs.entity.CsSession;
import com.moyz.adi.cs.enums.CsAgentWorkStatusEnum;
import com.moyz.adi.cs.enums.CsSessionStatusEnum;
import com.moyz.adi.cs.enums.CsSkillGroupEnum;
import com.moyz.adi.cs.mapper.CsAgentProfileMapper;
import com.moyz.adi.cs.mapper.CsSessionMapper;
import com.moyz.adi.cs.ws.CsWsEventType;
import com.moyz.adi.cs.ws.CsWsFrame;
import com.moyz.adi.cs.ws.CsWsRedisBroadcaster;
import com.moyz.adi.cs.ws.CsWsSessionRegistry;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.text.MessageFormat;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 人工坐席档案、在线状态与并发负载服务（同步 Redis 心跳缓存 {@code cs:agent:status:{userId}}）。
 */
@Slf4j
@Service
public class CsAgentProfileService extends ServiceImpl<CsAgentProfileMapper, CsAgentProfile> {

    public static final Duration AGENT_STATUS_TTL = Duration.ofSeconds(120);
    public static final int DEFAULT_MAX_CONCURRENT = 5;

    @Resource
    private CsSessionMapper csSessionMapper;

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Resource
    private CsWsRedisBroadcaster wsBroadcaster;

    @Resource
    private CsWsSessionRegistry wsSessionRegistry;

    public static String buildStatusRedisKey(Long userId) {
        return MessageFormat.format(RedisKeyConstant.CS_AGENT_STATUS, String.valueOf(userId));
    }

    @Transactional(rollbackFor = Exception.class)
    public CsAgentProfile getOrCreateProfile(User user) {
        if (user == null || user.getId() == null) {
            throw new BaseException(ErrorEnum.A_USER_NOT_AUTH.getCode(), "未登录坐席账号");
        }
        CsAgentProfile profile = findByUserId(user.getId());
        if (profile == null) {
            profile = new CsAgentProfile();
            profile.setUuid(UuidUtil.createShort());
            profile.setUserId(user.getId());
            profile.setUserUuid(StringUtils.defaultString(user.getUuid()));
            profile.setDisplayName(StringUtils.defaultIfBlank(user.getName(), user.getEmail()));
            profile.setWorkStatus(CsAgentWorkStatusEnum.OFFLINE.getValue());
            ArrayNode defaultSkills = JsonUtil.createArrayNode();
            defaultSkills.add(CsSkillGroupEnum.GENERAL.getValue());
            defaultSkills.add(CsSkillGroupEnum.PRE_SALE.getValue());
            defaultSkills.add(CsSkillGroupEnum.AFTER_SALE.getValue());
            profile.setSkillGroups(defaultSkills);
            profile.setMaxConcurrent(DEFAULT_MAX_CONCURRENT);
            profile.setCurrentLoad(0);
            profile.setLastHeartbeat(LocalDateTime.now());
            this.save(profile);
        }
        reconcileLoad(profile);
        return profile;
    }

    public CsAgentProfile findByUserId(Long userId) {
        if (userId == null || userId <= 0) {
            return null;
        }
        return this.lambdaQuery()
                .eq(CsAgentProfile::getUserId, userId)
                .eq(CsAgentProfile::getIsDeleted, false)
                .one();
    }

    public CsAgentProfile findByUserUuid(String userUuid) {
        if (StringUtils.isBlank(userUuid)) {
            return null;
        }
        return this.lambdaQuery()
                .eq(CsAgentProfile::getUserUuid, userUuid.trim())
                .eq(CsAgentProfile::getIsDeleted, false)
                .one();
    }

    public CsAgentProfile findByProfileUuidOrUserUuid(String uuid) {
        if (StringUtils.isBlank(uuid)) {
            return null;
        }
        String clean = uuid.trim();
        CsAgentProfile byUserUuid = findByUserUuid(clean);
        if (byUserUuid != null) {
            return byUserUuid;
        }
        return this.lambdaQuery()
                .eq(CsAgentProfile::getUuid, clean)
                .eq(CsAgentProfile::getIsDeleted, false)
                .one();
    }

    @Transactional(rollbackFor = Exception.class)
    public CsAgentProfile updateStatus(User user, CsAgentStatusReq req) {
        CsAgentProfile profile = getOrCreateProfile(user);
        if (req == null || StringUtils.isBlank(req.getWorkStatus())) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "坐席状态不能为空");
        }
        CsAgentWorkStatusEnum parsed = CsAgentWorkStatusEnum.fromValue(req.getWorkStatus());
        if (parsed == null) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "不支持的坐席状态: " + req.getWorkStatus());
        }
        profile.setWorkStatus(parsed.getValue());
        if (req.getSkillGroups() != null && !req.getSkillGroups().isEmpty()) {
            ArrayNode arr = JsonUtil.createArrayNode();
            Set<String> dedup = new LinkedHashSet<>();
            for (String sg : req.getSkillGroups()) {
                CsSkillGroupEnum e = CsSkillGroupEnum.fromValue(sg);
                if (e != null && dedup.add(e.getValue())) {
                    arr.add(e.getValue());
                }
            }
            if (!dedup.isEmpty()) {
                profile.setSkillGroups(arr);
            }
        }
        if (req.getMaxConcurrent() != null && req.getMaxConcurrent() >= 1 && req.getMaxConcurrent() <= 30) {
            profile.setMaxConcurrent(req.getMaxConcurrent());
        }
        profile.setLastHeartbeat(LocalDateTime.now());
        this.updateById(profile);

        syncRedisStatus(profile);
        pushStatusFrame(profile);
        return profile;
    }

    public CsAgentProfile heartbeat(Long userId) {
        CsAgentProfile profile = findByUserId(userId);
        if (profile == null) {
            return null;
        }
        profile.setLastHeartbeat(LocalDateTime.now());
        this.lambdaUpdate()
                .eq(CsAgentProfile::getId, profile.getId())
                .set(CsAgentProfile::getLastHeartbeat, profile.getLastHeartbeat())
                .update();
        syncRedisStatus(profile);
        return profile;
    }

    public int countOnlineAgents() {
        Long count = this.lambdaQuery()
                .eq(CsAgentProfile::getWorkStatus, CsAgentWorkStatusEnum.ONLINE.getValue())
                .eq(CsAgentProfile::getIsDeleted, false)
                .count();
        return count != null ? count.intValue() : 0;
    }

    public List<CsAgentProfile> listAvailableOnlineAgents() {
        List<CsAgentProfile> online = this.lambdaQuery()
                .eq(CsAgentProfile::getWorkStatus, CsAgentWorkStatusEnum.ONLINE.getValue())
                .eq(CsAgentProfile::getIsDeleted, false)
                .list();
        if (online == null || online.isEmpty()) {
            return List.of();
        }
        List<CsAgentProfile> available = new ArrayList<>();
        for (CsAgentProfile p : online) {
            int max = p.getMaxConcurrent() != null ? p.getMaxConcurrent() : DEFAULT_MAX_CONCURRENT;
            int load = p.getCurrentLoad() != null ? p.getCurrentLoad() : 0;
            if (load < max) {
                available.add(p);
            }
        }
        return available;
    }

    public List<CsAgentProfileResp> listTransferableAgents(Long excludeUserId) {
        List<CsAgentProfile> agents = this.lambdaQuery()
                .in(CsAgentProfile::getWorkStatus,
                        CsAgentWorkStatusEnum.ONLINE.getValue(),
                        CsAgentWorkStatusEnum.BUSY.getValue())
                .eq(CsAgentProfile::getIsDeleted, false)
                .orderByAsc(CsAgentProfile::getCurrentLoad)
                .list();
        if (agents == null) {
            return List.of();
        }
        return agents.stream()
                .filter(a -> excludeUserId == null || !excludeUserId.equals(a.getUserId()))
                .map(this::toResp)
                .toList();
    }

    public void incrementLoad(Long agentUserId) {
        CsAgentProfile profile = findByUserId(agentUserId);
        if (profile == null) {
            return;
        }
        int nextLoad = Math.max(0, (profile.getCurrentLoad() != null ? profile.getCurrentLoad() : 0)) + 1;
        profile.setCurrentLoad(nextLoad);
        this.lambdaUpdate()
                .eq(CsAgentProfile::getId, profile.getId())
                .set(CsAgentProfile::getCurrentLoad, nextLoad)
                .update();
        syncRedisStatus(profile);
        pushStatusFrame(profile);
    }

    public void decrementLoad(Long agentUserId) {
        CsAgentProfile profile = findByUserId(agentUserId);
        if (profile == null) {
            return;
        }
        int nextLoad = Math.max(0, (profile.getCurrentLoad() != null ? profile.getCurrentLoad() : 0) - 1);
        profile.setCurrentLoad(nextLoad);
        this.lambdaUpdate()
                .eq(CsAgentProfile::getId, profile.getId())
                .set(CsAgentProfile::getCurrentLoad, nextLoad)
                .update();
        syncRedisStatus(profile);
        pushStatusFrame(profile);
    }

    public void reconcileLoad(CsAgentProfile profile) {
        if (profile == null || profile.getUserId() == null || csSessionMapper == null) {
            return;
        }
        Long actual = csSessionMapper.selectCount(new LambdaQueryWrapper<CsSession>()
                .eq(CsSession::getAssignedAgentId, profile.getUserId())
                .eq(CsSession::getStatus, CsSessionStatusEnum.AGENT_SERVING.getValue())
                .eq(CsSession::getIsDeleted, false));
        int count = actual != null ? actual.intValue() : 0;
        if (!Integer.valueOf(count).equals(profile.getCurrentLoad())) {
            profile.setCurrentLoad(count);
            this.lambdaUpdate()
                    .eq(CsAgentProfile::getId, profile.getId())
                    .set(CsAgentProfile::getCurrentLoad, count)
                    .update();
        }
    }

    public boolean supportsSkillGroup(CsAgentProfile profile, String skillGroup) {
        List<String> skills = extractSkillGroups(profile);
        if (skills.isEmpty()) {
            return true;
        }
        if (StringUtils.isBlank(skillGroup) || CsSkillGroupEnum.GENERAL.getValue().equalsIgnoreCase(skillGroup)) {
            return true;
        }
        return skills.stream().anyMatch(s -> s.equalsIgnoreCase(skillGroup));
    }

    public List<String> extractSkillGroups(CsAgentProfile profile) {
        List<String> list = new ArrayList<>();
        if (profile == null || profile.getSkillGroups() == null || !profile.getSkillGroups().isArray()) {
            return list;
        }
        for (JsonNode n : profile.getSkillGroups()) {
            if (n != null && !n.isNull() && StringUtils.isNotBlank(n.asText())) {
                list.add(n.asText().trim().toUpperCase());
            }
        }
        return list;
    }

    public void syncRedisStatus(CsAgentProfile profile) {
        if (stringRedisTemplate == null || profile == null || profile.getUserId() == null) {
            return;
        }
        String key = buildStatusRedisKey(profile.getUserId());
        try {
            if (CsAgentWorkStatusEnum.OFFLINE.getValue().equals(profile.getWorkStatus())) {
                stringRedisTemplate.delete(key);
                return;
            }
            ObjectNode payload = JsonUtil.createObjectNode();
            payload.put("agentUuid", StringUtils.defaultString(profile.getUuid()));
            payload.put("userUuid", StringUtils.defaultString(profile.getUserUuid()));
            payload.put("displayName", StringUtils.defaultString(profile.getDisplayName()));
            payload.put("workStatus", StringUtils.defaultString(profile.getWorkStatus()));
            payload.put("maxConcurrent", profile.getMaxConcurrent() != null ? profile.getMaxConcurrent() : DEFAULT_MAX_CONCURRENT);
            payload.put("currentLoad", profile.getCurrentLoad() != null ? profile.getCurrentLoad() : 0);
            payload.set("skillGroups", profile.getSkillGroups() != null ? profile.getSkillGroups() : JsonUtil.createArrayNode());
            payload.put("updatedAt", System.currentTimeMillis());
            stringRedisTemplate.opsForValue().set(key, JsonUtil.toJson(payload), AGENT_STATUS_TTL);
        } catch (Exception e) {
            log.debug("Failed to sync agent status to Redis, userId={}: {}", profile.getUserId(), e.getMessage());
        }
    }

    public void pushStatusFrame(CsAgentProfile profile) {
        if (wsBroadcaster == null || profile == null || StringUtils.isBlank(profile.getUserUuid())) {
            return;
        }
        wsBroadcaster.sendToAgent(profile.getUserUuid(),
                CsWsFrame.of(CsWsEventType.AGENT_STATUS_UPDATED, null, toResp(profile)));
    }

    public CsAgentProfileResp toResp(CsAgentProfile profile) {
        boolean wsConnected = wsSessionRegistry != null
                && StringUtils.isNotBlank(profile.getUserUuid())
                && wsSessionRegistry.isAgentConnectedLocally(profile.getUserUuid());
        return CsAgentProfileResp.builder()
                .uuid(profile.getUuid())
                .userUuid(profile.getUserUuid())
                .displayName(profile.getDisplayName())
                .workStatus(profile.getWorkStatus())
                .skillGroups(extractSkillGroups(profile))
                .maxConcurrent(profile.getMaxConcurrent())
                .currentLoad(profile.getCurrentLoad())
                .lastHeartbeat(profile.getLastHeartbeat())
                .onlineWsConnected(wsConnected)
                .build();
    }
}
