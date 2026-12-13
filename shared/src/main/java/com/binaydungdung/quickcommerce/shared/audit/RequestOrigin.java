package com.binaydungdung.quickcommerce.shared.audit;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.security.Principal;
import java.util.UUID;

/**
 * Where the current HTTP request comes from: its signed-in account, IP address and user agent, read from the request
 * Spring keeps for the thread that handles it, the way Spring Data's AuditorAware finds the current user. The IP is
 * the client's own, not a proxy's, because the server reads X-Forwarded-For from trusted proxies. Outside a request,
 * such as in a job or a Kafka consumer, there is none of these, and the actor is the app itself. A request with no
 * signed-in account, such as a gateway's webhook, also counts as the app.
 */
record RequestOrigin(AuditActor actor, String ipAddress, String userAgent) {

    static final int MAX_USER_AGENT_LENGTH = 300;

    static RequestOrigin current() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (!(attributes instanceof ServletRequestAttributes servlet)) {
            return new RequestOrigin(AuditActor.system(), null, null);
        }
        HttpServletRequest request = servlet.getRequest();
        return new RequestOrigin(actor(request.getUserPrincipal()), request.getRemoteAddr(),
                truncate(request.getHeader(HttpHeaders.USER_AGENT)));
    }

    /** The access token's subject, and so the principal's name, is the account id. */
    private static AuditActor actor(Principal principal) {
        if (principal == null) {
            return AuditActor.system();
        }
        try {
            return AuditActor.account(UUID.fromString(principal.getName()));
        } catch (IllegalArgumentException e) {
            return AuditActor.system();
        }
    }

    private static String truncate(String userAgent) {
        if (userAgent == null || userAgent.length() <= MAX_USER_AGENT_LENGTH) {
            return userAgent;
        }
        return userAgent.substring(0, MAX_USER_AGENT_LENGTH);
    }
}
