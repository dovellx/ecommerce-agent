package com.moyz.adi.cs.auth;

import com.moyz.adi.common.base.ThreadContext;
import com.moyz.adi.cs.service.CsVisitorAuthService;
import jakarta.annotation.Resource;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * C 端访客/买家客服网关鉴权过滤器（运行于 {@code TokenFilter} 之前）。
 * <ol>
 *     <li>仅拦截 {@code /cs/api/} 子树；其他路径（如 {@code /admin/**}、{@code /user/**}）完全交由 {@code TokenFilter} 处理，
 *         因此访客令牌绝对无法访问 B 端管理接口或普通用户接口；</li>
 *     <li>{@code /cs/api/auth/} 放行匿名调用用于签发/续期 {@code visitor_token}；</li>
 *     <li>其余 {@code /cs/api/**} 强校验 {@code X-Visitor-Token}（或 {@code Authorization}），
 *         仅填充 {@link CsVisitorContext} 并标记 {@code ThreadContext.setCsApiRequest(true)}，
 *         不填充 {@code ThreadContext.currentUser}，确保与员工身份零交叉污染。</li>
 * </ol>
 */
@Slf4j
@Component
@Order(Ordered.LOWEST_PRECEDENCE - 3)
public class CsVisitorAuthFilter extends OncePerRequestFilter {

    public static final String CS_API_PREFIX = "/cs/api/";
    public static final String CS_AUTH_PREFIX = "/cs/api/auth/";
    public static final String CS_PUBLIC_FILES_PREFIX = "/cs/api/files/public/";
    public static final String CS_WS_CUSTOMER_PATH = "/ws/customer";
    public static final String VISITOR_TOKEN_HEADER = "X-Visitor-Token";

    @Resource
    private CsVisitorAuthService csVisitorAuthService;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String requestUri = request.getRequestURI();
        String path = requestUri.substring(request.getContextPath().length());

        boolean isCustomerWs = CS_WS_CUSTOMER_PATH.equals(path);
        if (!path.startsWith(CS_API_PREFIX) && !isCustomerWs) {
            filterChain.doFilter(request, response);
            return;
        }

        if (HttpMethod.OPTIONS.matches(request.getMethod())
                || path.startsWith(CS_AUTH_PREFIX)
                || (HttpMethod.GET.matches(request.getMethod()) && path.startsWith(CS_PUBLIC_FILES_PREFIX))) {
            ThreadContext.setCsApiRequest(true);
            try {
                filterChain.doFilter(request, response);
            } finally {
                CsVisitorContext.clear();
                ThreadContext.unload();
            }
            return;
        }

        String token = extractVisitorToken(request, isCustomerWs);
        if (StringUtils.isBlank(token)) {
            log.warn("CS Visitor API missing visitor token, uri:{}", requestUri);
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            return;
        }

        CsVisitorPrincipal principal = csVisitorAuthService.authenticate(token);
        if (principal == null) {
            log.warn("CS Visitor API invalid visitor token, uri:{}", requestUri);
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            return;
        }

        CsVisitorContext.setCurrentVisitor(principal);
        ThreadContext.setCsApiRequest(true);
        try {
            filterChain.doFilter(request, response);
        } finally {
            CsVisitorContext.clear();
            ThreadContext.unload();
        }
    }

    static String extractVisitorToken(HttpServletRequest request) {
        return extractVisitorToken(request, false);
    }

    static String extractVisitorToken(HttpServletRequest request, boolean allowQueryParam) {
        String headerToken = request.getHeader(VISITOR_TOKEN_HEADER);
        if (StringUtils.isNotBlank(headerToken)) {
            return headerToken.trim();
        }
        String auth = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (StringUtils.isNotBlank(auth)) {
            String trimmed = auth.trim();
            if (trimmed.regionMatches(true, 0, "Bearer ", 0, 7)) {
                return trimmed.substring(7).trim();
            }
            if (trimmed.regionMatches(true, 0, "Visitor ", 0, 8)) {
                return trimmed.substring(8).trim();
            }
            return trimmed;
        }
        if (allowQueryParam) {
            String queryToken = request.getParameter("token");
            if (StringUtils.isNotBlank(queryToken)) {
                return queryToken.trim();
            }
        }
        return null;
    }
}
