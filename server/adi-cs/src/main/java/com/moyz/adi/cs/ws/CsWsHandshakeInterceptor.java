package com.moyz.adi.cs.ws;

import com.moyz.adi.common.base.ThreadContext;
import com.moyz.adi.common.cosntant.RedisKeyConstant;
import com.moyz.adi.common.entity.User;
import com.moyz.adi.common.enums.UserRoleEnum;
import com.moyz.adi.common.util.JsonUtil;
import com.moyz.adi.cs.auth.CsVisitorContext;
import com.moyz.adi.cs.auth.CsVisitorPrincipal;
import com.moyz.adi.cs.service.CsVisitorAuthService;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

import java.text.MessageFormat;
import java.util.Map;

/**
 * WebSocket 握手鉴权拦截器：
 * <ul>
 *   <li>{@code /ws/customer}：校验 C 端访客令牌（{@code ?token=} 或请求头），写入 {@code customerId/customerUuid/visitorToken}；</li>
 *   <li>{@code /ws/agent}：校验员工登录令牌并严格校验 RBAC 角色 {@code AGENT} / {@code ADMIN}（非坐席角色返回 403）。</li>
 * </ul>
 */
@Slf4j
@Component
public class CsWsHandshakeInterceptor implements HandshakeInterceptor {

    public static final String ATTR_PRINCIPAL_TYPE = "csWsPrincipalType";
    public static final String ATTR_CUSTOMER_ID = "csWsCustomerId";
    public static final String ATTR_CUSTOMER_UUID = "csWsCustomerUuid";
    public static final String ATTR_VISITOR_TOKEN = "csWsVisitorToken";
    public static final String ATTR_AGENT_USER_ID = "csWsAgentUserId";
    public static final String ATTR_AGENT_USER_UUID = "csWsAgentUserUuid";
    public static final String ATTR_AGENT_NAME = "csWsAgentName";
    public static final String ATTR_AGENT_ROLE = "csWsAgentRole";

    @Resource
    private CsVisitorAuthService csVisitorAuthService;

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Override
    public boolean beforeHandshake(ServerHttpRequest request,
                                   ServerHttpResponse response,
                                   WebSocketHandler wsHandler,
                                   Map<String, Object> attributes) {
        String path = request.getURI().getPath();
        if (path != null && path.endsWith("/ws/customer")) {
            return authenticateCustomer(request, response, attributes);
        }
        if (path != null && path.endsWith("/ws/agent")) {
            return authenticateAgent(request, response, attributes);
        }
        response.setStatusCode(HttpStatus.FORBIDDEN);
        return false;
    }

    @Override
    public void afterHandshake(ServerHttpRequest request,
                               ServerHttpResponse response,
                               WebSocketHandler wsHandler,
                               Exception exception) {
        // No-op
    }

    private boolean authenticateCustomer(ServerHttpRequest request,
                                         ServerHttpResponse response,
                                         Map<String, Object> attributes) {
        CsVisitorPrincipal principal = CsVisitorContext.getCurrentVisitor();
        if (principal == null) {
            String token = extractToken(request, "X-Visitor-Token");
            if (StringUtils.isNotBlank(token) && csVisitorAuthService != null) {
                principal = csVisitorAuthService.authenticate(token);
            }
        }
        if (principal == null) {
            log.warn("Rejected /ws/customer handshake: invalid or missing visitor token");
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        }
        attributes.put(ATTR_PRINCIPAL_TYPE, CsWsBroadcastEnvelope.TARGET_CUSTOMER);
        attributes.put(ATTR_CUSTOMER_ID, principal.getCustomerId());
        attributes.put(ATTR_CUSTOMER_UUID, principal.getCustomerUuid());
        attributes.put(ATTR_VISITOR_TOKEN, principal.getVisitorToken());
        return true;
    }

    private boolean authenticateAgent(ServerHttpRequest request,
                                      ServerHttpResponse response,
                                      Map<String, Object> attributes) {
        User user = ThreadContext.getCurrentUser();
        if (user == null) {
            String token = extractToken(request, HttpHeaders.AUTHORIZATION);
            if (StringUtils.isNotBlank(token) && stringRedisTemplate != null) {
                String userJson = stringRedisTemplate.opsForValue().get(
                        MessageFormat.format(RedisKeyConstant.USER_TOKEN, token));
                if (StringUtils.isNotBlank(userJson)) {
                    user = JsonUtil.fromJson(userJson, User.class);
                }
            }
        }
        if (user == null) {
            log.warn("Rejected /ws/agent handshake: unauthenticated");
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        }
        if (!user.hasAnyRole(UserRoleEnum.ADMIN, UserRoleEnum.AGENT)) {
            log.warn("Rejected /ws/agent handshake: forbidden role={} userId={}", user.resolveRole(), user.getId());
            response.setStatusCode(HttpStatus.FORBIDDEN);
            return false;
        }
        attributes.put(ATTR_PRINCIPAL_TYPE, CsWsBroadcastEnvelope.TARGET_AGENT);
        attributes.put(ATTR_AGENT_USER_ID, user.getId());
        attributes.put(ATTR_AGENT_USER_UUID, user.getUuid());
        attributes.put(ATTR_AGENT_NAME, StringUtils.defaultIfBlank(user.getName(), user.getEmail()));
        attributes.put(ATTR_AGENT_ROLE, user.resolveRole().getValue());
        return true;
    }

    private String extractToken(ServerHttpRequest request, String primaryHeader) {
        if (request instanceof ServletServerHttpRequest servletReq) {
            HttpServletRequest httpReq = servletReq.getServletRequest();
            String header = httpReq.getHeader(primaryHeader);
            if (StringUtils.isNotBlank(header)) {
                return stripBearer(header);
            }
            String auth = httpReq.getHeader(HttpHeaders.AUTHORIZATION);
            if (StringUtils.isNotBlank(auth)) {
                return stripBearer(auth);
            }
            String queryToken = httpReq.getParameter("token");
            if (StringUtils.isNotBlank(queryToken)) {
                return queryToken.trim();
            }
        }
        String query = request.getURI().getQuery();
        if (StringUtils.isNotBlank(query)) {
            for (String part : query.split("&")) {
                if (part.startsWith("token=") && part.length() > 6) {
                    return part.substring(6).trim();
                }
            }
        }
        return null;
    }

    private String stripBearer(String raw) {
        String trimmed = raw.trim();
        if (trimmed.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return trimmed.substring(7).trim();
        }
        if (trimmed.regionMatches(true, 0, "Visitor ", 0, 8)) {
            return trimmed.substring(8).trim();
        }
        return trimmed;
    }
}
