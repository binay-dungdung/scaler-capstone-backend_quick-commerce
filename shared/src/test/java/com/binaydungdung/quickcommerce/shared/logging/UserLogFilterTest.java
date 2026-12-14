package com.binaydungdung.quickcommerce.shared.logging;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class UserLogFilterTest {

    private static final String ACCOUNT_ID = "4c2f8d61-0b6e-4a8e-9a57-2f0d3c8b1e01";

    private final UserLogFilter filter = new UserLogFilter();

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        MDC.clear();
    }

    @Test
    void doFilterWhenCallerIsAuthenticatedShouldPutAccountIdInLogContextWhileHandling() throws Exception {
        TestingAuthenticationToken caller = new TestingAuthenticationToken(ACCOUNT_ID, null, "ROLE_CUSTOMER");
        SecurityContextHolder.getContext().setAuthentication(caller);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/orders");
        AtomicReference<String> duringRequest = new AtomicReference<>();

        filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> duringRequest.set(MDC.get("user.id")));

        assertThat(duringRequest.get()).isEqualTo(ACCOUNT_ID);
        assertThat(request.getAttribute(UserLogFilter.ACCOUNT_ID_ATTRIBUTE)).isEqualTo(ACCOUNT_ID);
        assertThat(MDC.get("user.id")).isNull();
    }

    @Test
    void doFilterWhenCallerIsAnonymousShouldLeaveLogContextAlone() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken("key", "anonymousUser",
                AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/products");
        AtomicReference<String> duringRequest = new AtomicReference<>("not called");

        filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> duringRequest.set(MDC.get("user.id")));

        assertThat(duringRequest.get()).isNull();
        assertThat(request.getAttribute(UserLogFilter.ACCOUNT_ID_ATTRIBUTE)).isNull();
    }

    @Test
    void doFilterWhenNoOneIsAuthenticatedShouldLeaveLogContextAlone() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        AtomicReference<String> duringRequest = new AtomicReference<>("not called");

        filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> duringRequest.set(MDC.get("user.id")));

        assertThat(duringRequest.get()).isNull();
    }
}
