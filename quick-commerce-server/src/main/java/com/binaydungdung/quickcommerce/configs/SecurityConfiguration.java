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
import org.springframework.boot.actuate.health.HealthEndpoint;
import org.springframework.boot.actuate.info.InfoEndpoint;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Rules for every HTTP request. The API is stateless and callers send a bearer access token, so there are no server
 * sessions, no login form, no basic auth and no CSRF tokens. Health and info stay open for load balancers and
 * Kubernetes probes, and register (both steps), login (with a password, or with an SMS code in both its steps),
 * refresh and password reset stay open because the caller has no access token yet. Adding a mobile number needs a
 * signed-in account.
 * The public key set is open too, since other services fetch it to check our tokens. The API docs paths are open, but
 * the docs are served only when API_DOCS_ENABLED is true, so by default those paths answer 404. Error dispatches are
 * open so that a public request that fails gets its real error instead of a 401. Every other actuator endpoint, such as
 * metrics, is for platform admins only, because it shows how the system is doing and can grow to show more. Finding the
 * store that serves a location is open, because the app asks for the delivery location before the customer logs in.
 * Browsing and searching the catalog, and checking which products a store has in stock, are open for the same reason.
 * Adding categories and products is for catalog admins and platform admins. Receiving, writing off and looking at a
 * store's stock, seeing and moving a store's orders, adding and removing a store's riders, seeing its deliveries, and
 * listing one's own stores is for store operators and platform admins; the controllers then let a store operator reach
 * only the stores they run. Every other path under /api/v1/admin is for platform admins, whichever module serves it, so
 * a new admin endpoint cannot be left open by mistake. The cart is for customers, which every registered account is;
 * staff accounts without the role get no cart. Checking out, placing orders, and seeing, cancelling and following the
 * delivery of one's own orders are for customers too. The payment gateways' webhooks are open, because a gateway has no
 * access token; the payment module checks the signature of every webhook request instead, and a gateway that is turned
 * off has no webhook path. Seeing an order's payment is for platform admins. Seeing one's own rider record, starting
 * and ending shifts, reporting one's location, and picking up and delivering one's order is for riders. Every other
 * request needs a valid access token, checked by the decoder from the identity module. A missing or rejected token gets
 * 401 with a WWW-Authenticate: Bearer header, and a valid token without the role an endpoint needs gets 403.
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
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        return http
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests -> requests
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(EndpointRequest.to(HealthEndpoint.class, InfoEndpoint.class)).permitAll()
                        .requestMatchers(EndpointRequest.toAnyEndpoint()).hasRole(Role.PLATFORM_ADMIN.name())
                        .requestMatchers(HttpMethod.POST, PUBLIC_AUTH_PATHS).permitAll()
                        .requestMatchers(HttpMethod.GET, PublicKeyController.PATH).permitAll()
                        .requestMatchers(HttpMethod.GET, API_DOCS_PATHS).permitAll()
                        .requestMatchers(HttpMethod.GET, StoreController.SERVING_STORE_PATH).permitAll()
                        .requestMatchers(HttpMethod.GET, DeliveryEstimateController.PATH).permitAll()
                        .requestMatchers(HttpMethod.GET, CatalogController.PUBLIC_PATHS).permitAll()
                        .requestMatchers(HttpMethod.GET, AvailabilityController.PUBLIC_PATH).permitAll()
                        .requestMatchers(HttpMethod.POST, PAYMENT_WEBHOOK_PATHS).permitAll()
                        .requestMatchers(CATALOG_ADMIN_PATHS)
                        .hasAnyRole(Role.CATALOG_ADMIN.name(), Role.PLATFORM_ADMIN.name())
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
                        .requestMatchers(ADMIN_PATHS).hasRole(Role.PLATFORM_ADMIN.name())
                        .requestMatchers(CartController.ALL_PATHS).hasRole(Role.CUSTOMER.name())
                        .requestMatchers(CheckoutController.ALL_PATHS).hasRole(Role.CUSTOMER.name())
                        .requestMatchers(OrderController.ALL_PATHS).hasRole(Role.CUSTOMER.name())
                        .requestMatchers(RiderController.ALL_PATHS).hasRole(Role.RIDER.name())
                        .anyRequest().authenticated())
                .oauth2ResourceServer(resourceServer -> resourceServer.jwt(Customizer.withDefaults()))
                .build();
    }
}