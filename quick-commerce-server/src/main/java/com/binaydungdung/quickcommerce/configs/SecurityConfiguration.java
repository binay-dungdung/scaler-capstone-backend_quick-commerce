package com.binaydungdung.quickcommerce.configs;

import com.binaydungdung.quickcommerce.cart.controllers.CartController;
import com.binaydungdung.quickcommerce.catalog.controllers.AdminCatalogController;
import com.binaydungdung.quickcommerce.catalog.controllers.CatalogController;
import com.binaydungdung.quickcommerce.delivery.controllers.AdminDeliveryController;
import com.binaydungdung.quickcommerce.delivery.controllers.AdminRiderController;
import com.binaydungdung.quickcommerce.delivery.controllers.DeliveryEstimateController;
import com.binaydungdung.quickcommerce.delivery.controllers.RiderController;
import com.binaydungdung.quickcommerce.identity.api.account.Role;
import com.binaydungdung.quickcommerce.identity.otp.controllers.OtpLoginController;
import com.binaydungdung.quickcommerce.identity.token.controllers.PublicKeyController;
import com.binaydungdung.quickcommerce.inventory.controllers.AdminInventoryController;
import com.binaydungdung.quickcommerce.inventory.controllers.AvailabilityController;
import com.binaydungdung.quickcommerce.ordering.controllers.AdminOrderController;
import com.binaydungdung.quickcommerce.ordering.controllers.CheckoutController;
import com.binaydungdung.quickcommerce.ordering.controllers.OrderController;
import com.binaydungdung.quickcommerce.payment.controllers.RazorpayWebhookController;
import com.binaydungdung.quickcommerce.payment.controllers.SimulatedWebhookController;
import com.binaydungdung.quickcommerce.payment.controllers.StripeWebhookController;
import com.binaydungdung.quickcommerce.storenetwork.controllers.MyStoresController;
import com.binaydungdung.quickcommerce.storenetwork.controllers.StoreController;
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
 * Who may call which HTTP path. The API is stateless: callers send a bearer access token, so there are no server
 * sessions, login forms or CSRF tokens. A missing or bad token gets 401 and a token without the needed role gets 403.
 */
@Configuration
public class SecurityConfiguration {

    static final String[] PUBLIC_AUTH_PATHS = {
            "/api/v1/auth/register",
            "/api/v1/auth/register/confirm",
            "/api/v1/auth/login",
            "/api/v1/auth/refresh",
            "/api/v1/auth/password-reset",
            "/api/v1/auth/password-reset/confirm",
            OtpLoginController.SEND_PATH,
            OtpLoginController.LOGIN_PATH
    };

    static final String ADMIN_PATHS = "/api/v1/admin/**";

    static final String[] PAYMENT_WEBHOOK_PATHS = {
            SimulatedWebhookController.PATH,
            RazorpayWebhookController.PATH,
            StripeWebhookController.PATH
    };

    static final String[] CATALOG_ADMIN_PATHS = {
            AdminCatalogController.CATEGORIES_PATH + "/**",
            AdminCatalogController.PRODUCTS_PATH + "/**"
    };

    static final String[] API_DOCS_PATHS = {
            "/v3/api-docs",
            "/v3/api-docs/**",
            "/swagger-ui.html",
            "/swagger-ui/**"
    };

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
                        // Register, login, refresh and password reset: the caller has no access token yet
                        .requestMatchers(HttpMethod.POST, PUBLIC_AUTH_PATHS).permitAll()
                        // Public key set for other services; API docs are served only when API_DOCS_ENABLED is true
                        .requestMatchers(HttpMethod.GET, PublicKeyController.PATH).permitAll()
                        .requestMatchers(HttpMethod.GET, API_DOCS_PATHS).permitAll()
                        // Store lookup, delivery estimate, catalog and stock: the app shows them before login
                        .requestMatchers(HttpMethod.GET, StoreController.SERVING_STORE_PATH).permitAll()
                        .requestMatchers(HttpMethod.GET, DeliveryEstimateController.PATH).permitAll()
                        .requestMatchers(HttpMethod.GET, CatalogController.PUBLIC_PATHS).permitAll()
                        .requestMatchers(HttpMethod.GET, AvailabilityController.PUBLIC_PATH).permitAll()
                        // Gateways have no token; the payment module checks each webhook's signature instead
                        .requestMatchers(HttpMethod.POST, PAYMENT_WEBHOOK_PATHS).permitAll()
                        // Catalog edits for catalog admins
                        .requestMatchers(CATALOG_ADMIN_PATHS)
                        .hasAnyRole(Role.CATALOG_ADMIN.name(), Role.PLATFORM_ADMIN.name())
                        // Store stock, orders, riders and deliveries for store operators, limited to their own stores
                        .requestMatchers(AdminInventoryController.ALL_PATHS)
                        .hasAnyRole(Role.STORE_OPERATOR.name(), Role.PLATFORM_ADMIN.name())
                        .requestMatchers(AdminOrderController.ALL_PATHS)
                        .hasAnyRole(Role.STORE_OPERATOR.name(), Role.PLATFORM_ADMIN.name())
                        .requestMatchers(AdminRiderController.ALL_PATHS)
                        .hasAnyRole(Role.STORE_OPERATOR.name(), Role.PLATFORM_ADMIN.name())
                        .requestMatchers(AdminDeliveryController.ALL_PATHS)
                        .hasAnyRole(Role.STORE_OPERATOR.name(), Role.PLATFORM_ADMIN.name())
                        .requestMatchers(HttpMethod.GET, MyStoresController.PATH)
                        .hasAnyRole(Role.STORE_OPERATOR.name(), Role.PLATFORM_ADMIN.name())
                        // Every other admin path for platform admins, so a new admin endpoint is never left open
                        .requestMatchers(ADMIN_PATHS).hasRole(Role.PLATFORM_ADMIN.name())
                        // Cart, checkout and own orders for customers
                        .requestMatchers(CartController.ALL_PATHS).hasRole(Role.CUSTOMER.name())
                        .requestMatchers(CheckoutController.ALL_PATHS).hasRole(Role.CUSTOMER.name())
                        .requestMatchers(OrderController.ALL_PATHS).hasRole(Role.CUSTOMER.name())
                        // Shifts, location and deliveries for riders
                        .requestMatchers(RiderController.ALL_PATHS).hasRole(Role.RIDER.name())
                        // Everything else needs a valid access token
                        .anyRequest().authenticated())
                .oauth2ResourceServer(resourceServer -> resourceServer.jwt(Customizer.withDefaults()))
                .build();
    }

    /**
     * Prometheus has no access token, so the scrape is open, but only when actuator has its own port, which the
     * internal network reaches and the internet does not. On the API port it needs a platform admin like any other
     * actuator endpoint.
     */
    static AuthorizationManager<RequestAuthorizationContext> prometheusScrapeAccess(Environment environment) {
        return ManagementPortType.get(environment) == ManagementPortType.DIFFERENT
                ? SingleResultAuthorizationManager.permitAll()
                : AuthorityAuthorizationManager.hasRole(Role.PLATFORM_ADMIN.name());
    }
}