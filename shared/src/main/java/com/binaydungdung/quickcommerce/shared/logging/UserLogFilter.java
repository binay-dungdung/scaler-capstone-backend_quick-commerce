package com.binaydungdung.quickcommerce.shared.logging;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Puts the caller's account id in the log context as user.id for every line logged while the request is handled, so
 * Kibana can show everything one account did. The access token's subject is the account id, never an email or a
 * name, so no personal data goes into logs. It runs after security has read the token; the id is also left on the
 * request for {@link RequestLogFilter}, which writes its line after this filter has cleaned up.
 */
@Component
public class UserLogFilter extends OncePerRequestFilter {

    static final String ACCOUNT_ID_ATTRIBUTE = UserLogFilter.class.getName() + ".accountId";
    static final String USER_ID = "user.id";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {
            chain.doFilter(request, response);
            return;
        }
        request.setAttribute(ACCOUNT_ID_ATTRIBUTE, authentication.getName());
        MDC.put(USER_ID, authentication.getName());
        try {
            chain.doFilter(request, response);
        } finally {
            MDC.remove(USER_ID);
        }
    }
}
