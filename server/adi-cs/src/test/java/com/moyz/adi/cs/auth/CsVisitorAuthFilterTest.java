package com.moyz.adi.cs.auth;

import com.moyz.adi.common.base.ThreadContext;
import com.moyz.adi.common.filter.TokenFilter;
import com.moyz.adi.cs.service.CsVisitorAuthService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.annotation.Order;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CsVisitorAuthFilterTest {

    private CsVisitorAuthFilter filter;
    private CsVisitorAuthService authService;

    @BeforeEach
    void setup() {
        filter = new CsVisitorAuthFilter();
        authService = mock(CsVisitorAuthService.class);
        ReflectionTestUtils.setField(filter, "csVisitorAuthService", authService);
    }

    @AfterEach
    void cleanup() {
        CsVisitorContext.clear();
        ThreadContext.unload();
    }

    @Test
    void filterRunsBeforeTokenFilter() {
        assertTrue(CsVisitorAuthFilter.class.getAnnotation(Order.class).value()
                < TokenFilter.class.getAnnotation(Order.class).value());
    }

    @Test
    void nonCsApiPathsPassThroughUntouched() throws Exception {
        assertEquals(HttpServletResponse.SC_OK, run("GET", "", "/admin/ec/products", null, null, (req, resp) -> {
            assertFalse(ThreadContext.isCsApiRequest());
            assertNull(CsVisitorContext.getCurrentVisitor());
        }));
        assertEquals(HttpServletResponse.SC_OK, run("GET", "", "/cs/apix/sessions", null, null, (req, resp) -> {
            assertFalse(ThreadContext.isCsApiRequest());
        }));
        verifyNoInteractions(authService);
    }

    @Test
    void csAuthEndpointAllowsAnonymousAccessWithIsolationFlag() throws Exception {
        boolean[] sawCsFlag = new boolean[1];
        Object[] sawUser = new Object[1];
        int status = run("POST", "/api", "/api/cs/api/auth/visitor", null, null, (req, resp) -> {
            sawCsFlag[0] = ThreadContext.isCsApiRequest();
            sawUser[0] = ThreadContext.getCurrentUser();
        });
        assertEquals(HttpServletResponse.SC_OK, status);
        assertTrue(sawCsFlag[0]);
        assertNull(sawUser[0]);
        assertFalse(ThreadContext.isCsApiRequest());
        verifyNoInteractions(authService);
    }

    @Test
    void protectedCsApiRejectsMissingOrInvalidVisitorToken() throws Exception {
        assertEquals(HttpServletResponse.SC_UNAUTHORIZED, run("GET", "", "/cs/api/sessions", null, null, (req, resp) -> {}));
        when(authService.authenticate("bad-token")).thenReturn(null);
        assertEquals(HttpServletResponse.SC_UNAUTHORIZED, run("GET", "", "/cs/api/sessions", "bad-token", null, (req, resp) -> {}));
        assertNull(CsVisitorContext.getCurrentVisitor());
        assertFalse(ThreadContext.isCsApiRequest());
    }

    @Test
    void validVisitorTokenPopulatesContextWithoutStaffUserAndCleansUp() throws Exception {
        CsVisitorPrincipal principal = CsVisitorPrincipal.builder()
                .customerId(11L)
                .customerUuid("019b8500040070008000000000000001")
                .visitorToken("valid-visitor-token")
                .externalBuyerId("BUYER_1001")
                .nickname("林晓萌")
                .vipLevel("NORMAL")
                .channel("WEB")
                .build();
        when(authService.authenticate("valid-visitor-token")).thenReturn(principal);

        String[] seenUuid = new String[1];
        String[] seenBuyer = new String[1];
        boolean[] seenCsFlag = new boolean[1];
        Object[] seenStaff = new Object[1];

        int status = run("GET", "/api", "/api/cs/api/sessions", "valid-visitor-token", null, (req, resp) -> {
            seenUuid[0] = CsVisitorContext.requireCurrentCustomerUuid();
            seenBuyer[0] = CsVisitorContext.requireBoundBuyerId();
            seenCsFlag[0] = ThreadContext.isCsApiRequest();
            seenStaff[0] = ThreadContext.getCurrentUser();
        });

        assertEquals(HttpServletResponse.SC_OK, status);
        assertEquals("019b8500040070008000000000000001", seenUuid[0]);
        assertEquals("BUYER_1001", seenBuyer[0]);
        assertTrue(seenCsFlag[0]);
        assertNull(seenStaff[0]);
        assertNull(CsVisitorContext.getCurrentVisitor());
        assertFalse(ThreadContext.isCsApiRequest());

        // Also supports Authorization: Bearer <visitorToken>
        int bearerStatus = run("GET", "", "/cs/api/visitor/me", null, "Bearer valid-visitor-token", (req, resp) -> {
            assertEquals("BUYER_1001", CsVisitorContext.requireBoundBuyerId());
        });
        assertEquals(HttpServletResponse.SC_OK, bearerStatus);
    }

    private int run(String method, String contextPath, String uri, String visitorHeader, String authHeader,
                    FilterChain chain) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest(method, uri);
        request.setContextPath(contextPath);
        if (visitorHeader != null) {
            request.addHeader(CsVisitorAuthFilter.VISITOR_TOKEN_HEADER, visitorHeader);
        }
        if (authHeader != null) {
            request.addHeader("Authorization", authHeader);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, chain);
        return response.getStatus();
    }
}
