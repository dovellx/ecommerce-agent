package com.moyz.adi.common.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.Arrays;

/**
 * RBAC 用户角色枚举（对应 adi_user.role）。
 * <p>
 * User RBAC roles mapped to {@code adi_user.role}:
 * <ul>
 *     <li>{@link #ADMIN}: 超级管理员（全量权限，兼容原 is_admin = true）</li>
 *     <li>{@link #OPERATOR}: 客服运营 / 知识库管理员（机器人配置、KB/FAQ、工作流、工具、质检、大盘、模拟电商数据）</li>
 *     <li>{@link #AGENT}: 人工坐席（坐席工作台、快捷短语、工单处理）</li>
 *     <li>{@link #USER}: 普通登录用户</li>
 * </ul>
 */
@Getter
@AllArgsConstructor
public enum UserRoleEnum {

    ADMIN("ADMIN", "Super Administrator"),
    OPERATOR("OPERATOR", "Customer Service Operator"),
    AGENT("AGENT", "Customer Service Agent"),
    USER("USER", "Normal User");

    private final String value;
    private final String desc;

    /**
     * 按角色值大小写不敏感解析；未知或空白值返回 {@code null}。
     */
    public static UserRoleEnum fromValue(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim();
        return Arrays.stream(values())
                .filter(role -> role.value.equalsIgnoreCase(normalized))
                .findFirst()
                .orElse(null);
    }
}
