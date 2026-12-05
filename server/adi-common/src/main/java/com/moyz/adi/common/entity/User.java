package com.moyz.adi.common.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.moyz.adi.common.enums.UserRoleEnum;
import com.moyz.adi.common.enums.UserStatusEnum;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@EqualsAndHashCode(callSuper = true)
@Data
@TableName("adi_user")
@Schema(title = "User对象")
public class User extends BaseEntity {

    @Schema(name = "用户名称 | Username")
    @TableField("name")
    private String name;

    @TableField("email")
    private String email;

    @TableField("password")
    private String password;

    @TableField("uuid")
    private String uuid;

    @Schema(name = "token quota in one day")
    @TableField("quota_by_token_daily")
    private Integer quotaByTokenDaily;

    @Schema(name = "token quota in one month")
    @TableField("quota_by_token_monthly")
    private Integer quotaByTokenMonthly;

    @Schema(name = "request quota in one day")
    @TableField("quota_by_request_daily")
    private Integer quotaByRequestDaily;

    @Schema(name = "request quota in one month")
    @TableField("quota_by_request_monthly")
    private Integer quotaByRequestMonthly;

    @TableField("quota_by_image_daily")
    private Integer quotaByImageDaily;

    @TableField("quota_by_image_monthly")
    private Integer quotaByImageMonthly;

    @TableField("user_status")
    private UserStatusEnum userStatus;

    @TableField("active_time")
    private LocalDateTime activeTime;

    @Schema(title = "是否管理员（0：否，1：是） | Is Admin (0: No, 1: Yes)")
    @TableField(value = "is_admin")
    private Boolean isAdmin;

    @Schema(title = "用户角色（ADMIN/OPERATOR/AGENT/USER） | User RBAC Role")
    @TableField(value = "role")
    private String role;

    @Schema(name = "User locale preference, empty string means follow global setting")
    @TableField(value = "locale")
    private String locale = "";

    /**
     * 解析当前用户的有效 RBAC 角色：优先读取 {@link #role}，为空或历史缓存缺失时按 {@link #isAdmin} 向后兼容回退。
     */
    @JsonIgnore
    public UserRoleEnum resolveRole() {
        UserRoleEnum parsed = UserRoleEnum.fromValue(this.role);
        if (parsed != null) {
            return parsed;
        }
        return Boolean.TRUE.equals(this.isAdmin) ? UserRoleEnum.ADMIN : UserRoleEnum.USER;
    }

    @JsonIgnore
    public boolean isSuperAdmin() {
        return resolveRole() == UserRoleEnum.ADMIN;
    }

    /**
     * 运营与管理权限（ADMIN 或 OPERATOR）：允许维护知识库、工作流、MCP、客服机器人与模拟电商数据。
     */
    @JsonIgnore
    public boolean canManageOperations() {
        return hasAnyRole(UserRoleEnum.ADMIN, UserRoleEnum.OPERATOR);
    }

    @JsonIgnore
    public boolean hasAnyRole(UserRoleEnum... allowedRoles) {
        if (allowedRoles == null || allowedRoles.length == 0) {
            return false;
        }
        UserRoleEnum effectiveRole = resolveRole();
        for (UserRoleEnum allowed : allowedRoles) {
            if (effectiveRole == allowed) {
                return true;
            }
        }
        return false;
    }
}
