package com.binaydungdung.quickcommerce.searchserver.configs;

import com.binaydungdung.quickcommerce.identity.api.account.Role;
import com.binaydungdung.quickcommerce.search.controllers.AdminSearchController;
import com.binaydungdung.quickcommerce.search.controllers.ProductSearchController;
import jakarta.servlet.DispatcherType;
import org.springframework.boot.actuate.autoconfigure.security.servlet.EndpointRequest;
import org.springframework.boot.actuate.autoconfigure.web.server.ManagementPortType;
import org.springframework.boot.actuate.health.HealthEndpoint;
import org.springframework.boot.actuate.info.InfoEndpoint;
import org.springframework.boot.actuate.metrics.export.prometheus.PrometheusScrapeEndpoint;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.security.authorization.AuthorityAuthorizationManager;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.SingleResultAuthorizationManager;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

/**
 * Who may call which path on the search server: the same rules as the main server for the paths it serves, and every
 * other path refused, so a request that reaches this server by mistake gets nothing from it.
 */
@Configuration
public class SecurityConfiguration {

    static final String[] ADMIN_PATHS = {AdminSearchController.INDEX_PATH, AdminSearchController.REBUILD_PATH};

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, Environment environment) throws Exception {
        return http
                // No cookies or server sessions, so CSRF, basic auth, form login and logout pages are off
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // Browser apps on the origins in cors.allowed-origins; preflights are answered before the token check
                .cors(Customizer.withDefaults())
                .authorizeHttpRequests(requests -> requests
                        // A failed public request gets its real error, not a 401
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        // Health and info for load balancers and probes; other actuator endpoints for platform admins
                        .requestMatchers(EndpointRequest.to(HealthEndpoint.class, InfoEndpoint.class)).permitAll()
                        .requestMatchers(EndpointRequest.to(PrometheusScrapeEndpoint.class))
                        .access(prometheusScrapeAccess(environment))
                        .requestMatchers(EndpointRequest.toAnyEndpoint()).hasRole(Role.PLATFORM_ADMIN.name())
                        // Search and suggestions: the app shows them before login
                        .requestMatchers(HttpMethod.GET, ProductSearchController.SEARCH_PATH,
                                ProductSearchController.SUGGEST_PATH).permitAll()
                        // The index status and rebuild for platform admins
                        .requestMatchers(ADMIN_PATHS).hasRole(Role.PLATFORM_ADMIN.name())
                        // Everything else is served by another server
                        .anyRequest().denyAll())
                .oauth2ResourceServer(resourceServer -> resourceServer.jwt(Customizer.withDefaults()))
                .build();
    }

    /**
     * Prometheus has no access token, so the scrape is open, but only when actuator has its own port, which the
     * internal network reaches and the internet does not. On the API port it needs a platform admin.
     */
    static AuthorizationManager<RequestAuthorizationContext> prometheusScrapeAccess(Environment environment) {
        return ManagementPortType.get(environment) == ManagementPortType.DIFFERENT
                ? SingleResultAuthorizationManager.permitAll()
                : AuthorityAuthorizationManager.hasRole(Role.PLATFORM_ADMIN.name());
    }
}
