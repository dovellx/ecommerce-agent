package com.moyz.adi.common.interceptor;

import com.moyz.adi.common.annotation.RequireRoles;
import com.moyz.adi.common.base.ThreadContext;
import com.moyz.adi.common.entity.User;
import com.moyz.adi.common.enums.UserRoleEnum;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Arrays;

/**
 * RBAC 角色授权闸：
 * <ol>
 *     <li>优先解析处理器方法或类上的 {@link RequireRoles}（方法级优先覆盖类级），命中任一角色放行；</li>
 *     <li>未标注 {@link RequireRoles} 但位于 {@code com.moyz.adi.admin*} 包下的处理器默认 fail-closed，
 *         仅允许 {@link UserRoleEnum#ADMIN} 访问（兼容历史 {@code is_admin = true}）；</li>
 *     <li>未登录返回 {@code 401 Unauthorized}，已登录但角色不足返回 {@code 403 Forbidden}。</li>
 * </ol>
 * <p>
 * Role-based authorization gate resolved from {@link RequireRoles} annotations (method overrides class)
 * with a fail-closed {@link UserRoleEnum#ADMIN} default for handlers in {@code com.moyz.adi.admin*}.
 * Returns 401 when unauthenticated and 403 when authenticated without a matching role.
 * </p>
 */
@Slf4j
@Component
public class AdminAuthInterceptor implements HandlerInterceptor {

    private static final String ADMIN_PACKAGE_PREFIX = "com.moyz.adi.admin";
    private static final UserRoleEnum[] DEFAULT_ADMIN_ROLES = new UserRoleEnum[]{UserRoleEnum.ADMIN};

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (request.getDispatcherType() == DispatcherType.ASYNC
                || request.getDispatcherType() == DispatcherType.ERROR) {
            return true;
        }
        if (!(handler instanceof HandlerMethod handlerMethod)) {
            return true;
        }

        UserRoleEnum[] requiredRoles = resolveRequiredRoles(handlerMethod);
        if (requiredRoles == null) {
            return true;
        }

        User user = ThreadContext.getCurrentUser();
        if (null == user) {
            log.warn("Unauthenticated access to protected endpoint:{}", request.getRequestURI());
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            return false;
        }

        if (!user.hasAnyRole(requiredRoles)) {
            log.warn("Forbidden access to {}, userId:{}, role:{}, requiredRoles:{}",
                    request.getRequestURI(), user.getId(), user.resolveRole(), Arrays.toString(requiredRoles));
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            return false;
        }
        return true;
    }

    private static UserRoleEnum[] resolveRequiredRoles(HandlerMethod handlerMethod) {
        RequireRoles methodAnnotation = AnnotatedElementUtils.findMergedAnnotation(
                handlerMethod.getMethod(), RequireRoles.class);
        if (methodAnnotation != null) {
            return methodAnnotation.value();
        }
        RequireRoles classAnnotation = AnnotatedElementUtils.findMergedAnnotation(
                handlerMethod.getBeanType(), RequireRoles.class);
        if (classAnnotation != null) {
            return classAnnotation.value();
        }
        if (handlerMethod.getBeanType().getPackageName().startsWith(ADMIN_PACKAGE_PREFIX)) {
            return DEFAULT_ADMIN_ROLES;
        }
        return null;
    }
}
