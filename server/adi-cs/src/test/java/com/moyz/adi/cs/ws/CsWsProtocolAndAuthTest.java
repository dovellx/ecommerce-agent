package com.moyz.adi.cs.ws;

import com.moyz.adi.common.base.ThreadContext;
import com.moyz.adi.common.cosntant.RedisKeyConstant;
import com.moyz.adi.common.entity.User;
import com.moyz.adi.common.enums.UserRoleEnum;
import com.moyz.adi.common.util.JsonUtil;
import com.moyz.adi.cs.auth.CsVisitorAuthFilter;
import com.moyz.adi.cs.auth.CsVisitorContext;
import com.moyz.adi.cs.auth.CsVisitorPrincipal;
import com.moyz.adi.cs.service.CsVisitorAuthService;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.connection.DefaultMessage;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;

import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class CsWsProtocolAndAuthTest {

    private CsWsHandshakeInterceptor interceptor;
    private CsVisitorAuthService visitorAuthService;
    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOps;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        interceptor = new CsWsHandshakeInterceptor();
        visitorAuthService = mock(CsVisitorAuthService.class);
        redisTemplate = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        ReflectionTestUtils.setField(interceptor, "csVisitorAuthService", visitorAuthService);
        ReflectionTestUtils.setField(interceptor, "stringRedisTemplate", redisTemplate);
    }

    @AfterEach
    void tearDown() {
        CsVisitorContext.clear();
        ThreadContext.unload();
    }

    @Test
    void customerHandshakeValidatesVisitorTokenAndRejectsInvalid() {
        CsVisitorPrincipal principal = CsVisitorPrincipal.builder()
                .customerId(101L)
                .customerUuid("019b8500040070008000000000000099")
                .visitorToken("vt-ok")
                .externalBuyerId("BUYER_1001")
                .vipLevel("VIP")
                .build();
        when(visitorAuthService.authenticate("vt-ok")).thenReturn(principal);

        MockHttpServletRequest okReq = new MockHttpServletRequest("GET", "/ws/customer");
        okReq.addParameter("token", "vt-ok");
        MockHttpServletResponse okResp = new MockHttpServletResponse();
        Map<String, Object> attrs = new HashMap<>();

        boolean allowed = interceptor.beforeHandshake(
                new ServletServerHttpRequest(okReq),
                new ServletServerHttpResponse(okResp),
                mock(WebSocketHandler.class),
                attrs);
        assertTrue(allowed);
        assertEquals("CUSTOMER", attrs.get(CsWsHandshakeInterceptor.ATTR_PRINCIPAL_TYPE));
        assertEquals("019b8500040070008000000000000099", attrs.get(CsWsHandshakeInterceptor.ATTR_CUSTOMER_UUID));

        MockHttpServletRequest badReq = new MockHttpServletRequest("GET", "/ws/customer");
        badReq.addParameter("token", "vt-bad");
        MockHttpServletResponse badResp = new MockHttpServletResponse();
        assertFalse(interceptor.beforeHandshake(
                new ServletServerHttpRequest(badReq),
                new ServletServerHttpResponse(badResp),
                mock(WebSocketHandler.class),
                new HashMap<>()));
        assertEquals(HttpStatus.UNAUTHORIZED.value(), badResp.getStatus());
    }

    @Test
    void agentHandshakeEnforcesAgentAndAdminRbacOnly() {
        stubStaffToken("tok-agent", 21L, "agent-uuid-1", UserRoleEnum.AGENT);
        stubStaffToken("tok-admin", 1L, "admin-uuid-1", UserRoleEnum.ADMIN);
        stubStaffToken("tok-op", 22L, "op-uuid-1", UserRoleEnum.OPERATOR);
        stubStaffToken("tok-user", 23L, "user-uuid-1", UserRoleEnum.USER);

        Map<String, Object> agentAttrs = new HashMap<>();
        assertTrue(runAgentHandshake("tok-agent", agentAttrs).getStatus() == HttpStatus.OK.value());
        assertEquals("agent-uuid-1", agentAttrs.get(CsWsHandshakeInterceptor.ATTR_AGENT_USER_UUID));

        assertEquals(HttpStatus.OK.value(), runAgentHandshake("tok-admin", new HashMap<>()).getStatus());
        assertEquals(HttpStatus.FORBIDDEN.value(), runAgentHandshake("tok-op", new HashMap<>()).getStatus());
        assertEquals(HttpStatus.FORBIDDEN.value(), runAgentHandshake("tok-user", new HashMap<>()).getStatus());
        assertEquals(HttpStatus.UNAUTHORIZED.value(), runAgentHandshake("missing", new HashMap<>()).getStatus());
    }

    @Test
    void redisBroadcasterPublishesAndDeliversCrossInstanceFrames() throws Exception {
        CsWsSessionRegistry registry = new CsWsSessionRegistry();
        CsWsRedisBroadcaster broadcaster = new CsWsRedisBroadcaster();
        ReflectionTestUtils.setField(broadcaster, "stringRedisTemplate", redisTemplate);
        ReflectionTestUtils.setField(broadcaster, "sessionRegistry", registry);

        WebSocketSession customerWs = mock(WebSocketSession.class);
        when(customerWs.getId()).thenReturn("ws-c1");
        when(customerWs.isOpen()).thenReturn(true);
        registry.registerCustomer("cust-uuid-1", customerWs);

        WebSocketSession agentWs = mock(WebSocketSession.class);
        when(agentWs.getId()).thenReturn("ws-a1");
        when(agentWs.isOpen()).thenReturn(true);
        registry.registerAgent("agent-uuid-1", agentWs);

        CsWsFrame frame = CsWsFrame.of(CsWsEventType.MSG_NEW, "sess-uuid-1", Map.of("hello", "world"));
        broadcaster.sendToCustomer("cust-uuid-1", frame);

        ArgumentCaptor<String> jsonCaptor = ArgumentCaptor.forClass(String.class);
        verify(redisTemplate).convertAndSend(eq(RedisKeyConstant.CS_WS_BROADCAST), jsonCaptor.capture());

        // Simulate Redis Pub/Sub callback delivering envelope to local instance
        byte[] body = jsonCaptor.getValue().getBytes(StandardCharsets.UTF_8);
        broadcaster.onMessage(new DefaultMessage(RedisKeyConstant.CS_WS_BROADCAST.getBytes(StandardCharsets.UTF_8), body), null);

        ArgumentCaptor<TextMessage> msgCaptor = ArgumentCaptor.forClass(TextMessage.class);
        verify(customerWs, times(1)).sendMessage(msgCaptor.capture());
        assertTrue(msgCaptor.getValue().getPayload().contains("MSG_NEW"));
        assertTrue(msgCaptor.getValue().getPayload().contains("sess-uuid-1"));
        verify(agentWs, never()).sendMessage(any());

        // Broadcast to all agents
        broadcaster.deliverLocally(CsWsBroadcastEnvelope.builder()
                .targetType(CsWsBroadcastEnvelope.TARGET_ALL_AGENTS)
                .frame(CsWsFrame.of(CsWsEventType.QUEUE_UPDATED, "sess-uuid-1", Map.of("action", "ENQUEUED")))
                .build());
        verify(agentWs, times(1)).sendMessage(any(TextMessage.class));
    }

    @Test
    void visitorFilterSupportsCustomerWsQueryTokenAndPublicCsFiles() throws Exception {
        CsVisitorAuthFilter filter = new CsVisitorAuthFilter();
        ReflectionTestUtils.setField(filter, "csVisitorAuthService", visitorAuthService);

        CsVisitorPrincipal principal = CsVisitorPrincipal.builder()
                .customerId(12L)
                .customerUuid("cust-uuid-2")
                .visitorToken("ws-tok")
                .build();
        when(visitorAuthService.authenticate("ws-tok")).thenReturn(principal);

        MockHttpServletRequest wsReq = new MockHttpServletRequest("GET", "/ws/customer");
        wsReq.addParameter("token", "ws-tok");
        MockHttpServletResponse wsResp = new MockHttpServletResponse();
        boolean[] sawVisitor = new boolean[1];
        filter.doFilter(wsReq, wsResp, (req, resp) -> {
            sawVisitor[0] = ThreadContext.isCsApiRequest()
                    && "cust-uuid-2".equals(CsVisitorContext.requireCurrentCustomerUuid())
                    && ThreadContext.getCurrentUser() == null;
        });
        assertEquals(HttpServletResponse.SC_OK, wsResp.getStatus());
        assertTrue(sawVisitor[0]);

        MockHttpServletRequest pubFileReq = new MockHttpServletRequest("GET", "/cs/api/files/public/019b8500040070008000000000000001.png");
        MockHttpServletResponse pubFileResp = new MockHttpServletResponse();
        boolean[] sawPublicFlag = new boolean[1];
        filter.doFilter(pubFileReq, pubFileResp, (req, resp) -> {
            sawPublicFlag[0] = ThreadContext.isCsApiRequest() && ThreadContext.getCurrentUser() == null;
        });
        assertEquals(HttpServletResponse.SC_OK, pubFileResp.getStatus());
        assertTrue(sawPublicFlag[0]);
    }

    private MockHttpServletResponse runAgentHandshake(String token, Map<String, Object> attrs) {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/ws/agent");
        req.addParameter("token", token);
        MockHttpServletResponse resp = new MockHttpServletResponse();
        interceptor.beforeHandshake(
                new ServletServerHttpRequest(req),
                new ServletServerHttpResponse(resp),
                mock(WebSocketHandler.class),
                attrs);
        return resp;
    }

    private void stubStaffToken(String token, Long userId, String uuid, UserRoleEnum role) {
        User u = new User();
        u.setId(userId);
        u.setUuid(uuid);
        u.setName("Staff-" + role.getValue());
        u.setRole(role.getValue());
        u.setIsAdmin(role == UserRoleEnum.ADMIN);
        when(valueOps.get(MessageFormat.format(RedisKeyConstant.USER_TOKEN, token)))
                .thenReturn(JsonUtil.toJson(u));
    }
}
