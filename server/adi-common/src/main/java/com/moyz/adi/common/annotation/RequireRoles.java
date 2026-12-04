package com.moyz.adi.common.annotation;

import com.moyz.adi.common.enums.UserRoleEnum;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 基于角色的细粒度访问控制注解。
 * <p>
 * 可标注在 Controller 类或方法上；方法级注解优先并覆盖类级注解。
 * 位于 {@code com.moyz.adi.admin.*} 包下但未标注此注解的控制器默认仅允许 {@link UserRoleEnum#ADMIN} 访问（fail-closed）。
 * </p>
 * <p>
 * Role-based access control annotation applicable to controller classes or handler methods.
 * Method-level annotations take precedence over class-level annotations. Controllers under
 * {@code com.moyz.adi.admin.*} without this annotation default to {@link UserRoleEnum#ADMIN} only.
 * </p>
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface RequireRoles {

    /**
     * 允许访问的角色集合（命中任一角色即放行）| Allowed roles (any match grants access).
     */
    UserRoleEnum[] value();
}
