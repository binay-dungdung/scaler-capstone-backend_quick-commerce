package com.binaydungdung.quickcommerce.shared.logging;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.spi.LoggingEventBuilder;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Writes one line per API request once it is answered: method, path, status, time taken and the caller's account,
 * on the http.access logger, so it can be turned down on its own. In ECS logs the values are also fields
 * (http.request.method, url.path, http.response.status_code, event.duration in nanoseconds, user.id), and the line
 * carries the request's trace id, so one search in Kibana finds the request and everything it caused. The query string
 * is left out because it can hold personal data, and actuator calls are left out because probes and scrapes would
 * drown the rest. It runs just inside the filter that starts the request's trace, before security, so requests that
 * security turns away are logged too.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 2)
public class RequestLogFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger("http.access");

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return request.getRequestURI().startsWith("/actuator") || !log.isInfoEnabled();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long start = System.nanoTime();
        try {
            chain.doFilter(request, response);
        } finally {
            long nanos = System.nanoTime() - start;
            String accountId = (String) request.getAttribute(UserLogFilter.ACCOUNT_ID_ATTRIBUTE);
            LoggingEventBuilder line = log.atInfo()
                    .setMessage("{} {} {} {} ms")
                    .addArgument(request.getMethod())
                    .addArgument(request.getRequestURI())
                    .addArgument(response.getStatus())
                    .addArgument(nanos / 1_000_000)
                    .addKeyValue("http.request.method", request.getMethod())
                    .addKeyValue("url.path", request.getRequestURI())
                    .addKeyValue("http.response.status_code", response.getStatus())
                    .addKeyValue("event.duration", nanos);
            if (accountId != null) {
                line = line.addKeyValue("user.id", accountId);
            }
            line.log();
        }
    }
}
