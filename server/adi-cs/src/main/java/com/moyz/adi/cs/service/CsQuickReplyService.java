package com.moyz.adi.cs.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.moyz.adi.common.entity.User;
import com.moyz.adi.common.enums.ErrorEnum;
import com.moyz.adi.common.exception.BaseException;
import com.moyz.adi.common.util.UuidUtil;
import com.moyz.adi.cs.dto.CsQuickReplyResp;
import com.moyz.adi.cs.dto.CsQuickReplySaveReq;
import com.moyz.adi.cs.entity.CsQuickReply;
import com.moyz.adi.cs.enums.CsQuickReplyScopeEnum;
import com.moyz.adi.cs.mapper.CsQuickReplyMapper;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;

/**
 * 人工坐席快捷短语库 CRUD 服务（支持全局 GLOBAL + 个人 PERSONAL 作用域）。
 */
@Slf4j
@Service
public class CsQuickReplyService extends ServiceImpl<CsQuickReplyMapper, CsQuickReply> {

    public List<CsQuickReplyResp> listForUser(User user, String scopeFilter, String category, String keyword) {
        if (user == null || user.getId() == null) {
            throw new BaseException(ErrorEnum.A_USER_NOT_AUTH.getCode(), "未登录");
        }
        LambdaQueryWrapper<CsQuickReply> wrapper = new LambdaQueryWrapper<CsQuickReply>()
                .eq(CsQuickReply::getIsDeleted, false);

        CsQuickReplyScopeEnum parsedScope = CsQuickReplyScopeEnum.fromValue(scopeFilter);
        if (parsedScope == CsQuickReplyScopeEnum.GLOBAL) {
            wrapper.eq(CsQuickReply::getScope, CsQuickReplyScopeEnum.GLOBAL.getValue());
        } else if (parsedScope == CsQuickReplyScopeEnum.PERSONAL) {
            wrapper.eq(CsQuickReply::getScope, CsQuickReplyScopeEnum.PERSONAL.getValue())
                    .eq(CsQuickReply::getOwnerUserId, user.getId());
        } else {
            wrapper.and(w -> w.eq(CsQuickReply::getScope, CsQuickReplyScopeEnum.GLOBAL.getValue())
                    .or(p -> p.eq(CsQuickReply::getScope, CsQuickReplyScopeEnum.PERSONAL.getValue())
                            .eq(CsQuickReply::getOwnerUserId, user.getId())));
        }

        if (StringUtils.isNotBlank(category)) {
            wrapper.eq(CsQuickReply::getCategory, category.trim());
        }
        if (StringUtils.isNotBlank(keyword)) {
            String kw = keyword.trim();
            wrapper.and(w -> w.like(CsQuickReply::getShortcut, kw)
                    .or().like(CsQuickReply::getTitle, kw)
                    .or().like(CsQuickReply::getContent, kw));
        }
        wrapper.orderByDesc(CsQuickReply::getUseCount).orderByDesc(CsQuickReply::getId);

        return this.list(wrapper).stream().map(this::toResp).toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public CsQuickReplyResp saveOrUpdate(User user, CsQuickReplySaveReq req) {
        if (user == null || user.getId() == null) {
            throw new BaseException(ErrorEnum.A_USER_NOT_AUTH.getCode(), "未登录");
        }
        if (req == null || StringUtils.isBlank(req.getTitle()) || StringUtils.isBlank(req.getContent())) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "快捷短语标题与内容不能为空");
        }
        CsQuickReplyScopeEnum scope = CsQuickReplyScopeEnum.fromValue(req.getScope());
        if (scope == null) {
            scope = user.canManageOperations() ? CsQuickReplyScopeEnum.GLOBAL : CsQuickReplyScopeEnum.PERSONAL;
        }
        if (scope == CsQuickReplyScopeEnum.GLOBAL && !user.canManageOperations()) {
            throw new BaseException(ErrorEnum.A_USER_NOT_AUTH.getCode(), "仅管理员或运营可维护全局快捷短语，坐席请保存为个人短语");
        }

        String shortcut = normalizeShortcut(req.getShortcut());
        if (StringUtils.isNotBlank(req.getUuid())) {
            CsQuickReply existing = this.lambdaQuery()
                    .eq(CsQuickReply::getUuid, req.getUuid().trim())
                    .eq(CsQuickReply::getIsDeleted, false)
                    .one();
            if (existing == null) {
                throw new BaseException(ErrorEnum.A_DATA_NOT_FOUND.getCode(), "快捷短语不存在: " + req.getUuid());
            }
            verifyWritePermission(user, existing);
            existing.setCategory(StringUtils.defaultIfBlank(req.getCategory(), "通用"));
            existing.setShortcut(shortcut);
            existing.setTitle(req.getTitle().trim());
            existing.setContent(req.getContent().trim());
            existing.setScope(scope.getValue());
            if (scope == CsQuickReplyScopeEnum.GLOBAL) {
                existing.setOwnerUserId(0L);
                existing.setOwnerUserUuid("");
            } else {
                existing.setOwnerUserId(user.getId());
                existing.setOwnerUserUuid(StringUtils.defaultString(user.getUuid()));
            }
            this.updateById(existing);
            return toResp(existing);
        }

        CsQuickReply entity = new CsQuickReply();
        entity.setUuid(UuidUtil.createShort());
        entity.setCategory(StringUtils.defaultIfBlank(req.getCategory(), "通用"));
        entity.setShortcut(shortcut);
        entity.setTitle(req.getTitle().trim());
        entity.setContent(req.getContent().trim());
        entity.setScope(scope.getValue());
        if (scope == CsQuickReplyScopeEnum.GLOBAL) {
            entity.setOwnerUserId(0L);
            entity.setOwnerUserUuid("");
        } else {
            entity.setOwnerUserId(user.getId());
            entity.setOwnerUserUuid(StringUtils.defaultString(user.getUuid()));
        }
        entity.setUseCount(0);
        this.save(entity);
        return toResp(entity);
    }

    @Transactional(rollbackFor = Exception.class)
    public boolean softDelete(User user, String uuid) {
        if (user == null || user.getId() == null) {
            throw new BaseException(ErrorEnum.A_USER_NOT_AUTH.getCode(), "未登录");
        }
        CsQuickReply existing = this.lambdaQuery()
                .eq(CsQuickReply::getUuid, StringUtils.trimToEmpty(uuid))
                .eq(CsQuickReply::getIsDeleted, false)
                .one();
        if (existing == null) {
            throw new BaseException(ErrorEnum.A_DATA_NOT_FOUND.getCode(), "快捷短语不存在: " + uuid);
        }
        verifyWritePermission(user, existing);
        return this.lambdaUpdate()
                .eq(CsQuickReply::getId, existing.getId())
                .set(CsQuickReply::getIsDeleted, true)
                .update();
    }

    public CsQuickReplyResp incrementUseCount(String uuid) {
        CsQuickReply existing = this.lambdaQuery()
                .eq(CsQuickReply::getUuid, StringUtils.trimToEmpty(uuid))
                .eq(CsQuickReply::getIsDeleted, false)
                .one();
        if (existing == null) {
            throw new BaseException(ErrorEnum.A_DATA_NOT_FOUND.getCode(), "快捷短语不存在: " + uuid);
        }
        int next = (existing.getUseCount() != null ? existing.getUseCount() : 0) + 1;
        existing.setUseCount(next);
        this.lambdaUpdate()
                .eq(CsQuickReply::getId, existing.getId())
                .set(CsQuickReply::getUseCount, next)
                .update();
        return toResp(existing);
    }

    private void verifyWritePermission(User user, CsQuickReply reply) {
        if (CsQuickReplyScopeEnum.GLOBAL.getValue().equals(reply.getScope())) {
            if (!user.canManageOperations()) {
                throw new BaseException(ErrorEnum.A_USER_NOT_AUTH.getCode(), "无权修改全局快捷短语");
            }
            return;
        }
        if (!Objects.equals(reply.getOwnerUserId(), user.getId()) && !user.canManageOperations()) {
            throw new BaseException(ErrorEnum.A_USER_NOT_AUTH.getCode(), "无权修改他人的个人快捷短语");
        }
    }

    private String normalizeShortcut(String raw) {
        if (StringUtils.isBlank(raw)) {
            return "";
        }
        String trimmed = raw.trim();
        return trimmed.startsWith("/") ? trimmed : "/" + trimmed;
    }

    public CsQuickReplyResp toResp(CsQuickReply entity) {
        return CsQuickReplyResp.builder()
                .uuid(entity.getUuid())
                .category(entity.getCategory())
                .shortcut(entity.getShortcut())
                .title(entity.getTitle())
                .content(entity.getContent())
                .scope(entity.getScope())
                .ownerUserUuid(entity.getOwnerUserUuid())
                .useCount(entity.getUseCount())
                .createTime(entity.getCreateTime())
                .updateTime(entity.getUpdateTime())
                .build();
    }
}
