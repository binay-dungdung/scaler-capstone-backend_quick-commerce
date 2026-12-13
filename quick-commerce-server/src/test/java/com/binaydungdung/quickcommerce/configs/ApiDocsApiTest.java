package com.binaydungdung.quickcommerce.configs;

import com.binaydungdung.quickcommerce.support.ServerTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@TestPropertySource(properties = "API_DOCS_ENABLED=true")
class ApiDocsApiTest extends ServerTestBase {

    private static final List<String> RATE_LIMITED_OPERATIONS = List.of(
            "POST /api/v1/auth/register",
            "POST /api/v1/auth/register/confirm",
            "POST /api/v1/auth/login",
            "POST /api/v1/auth/refresh",
            "POST /api/v1/auth/password-reset",
            "POST /api/v1/auth/password-reset/confirm",
            "POST /api/v1/auth/otp",
            "POST /api/v1/auth/otp/login",
            "POST /api/v1/accounts/me/mobile-number/code",
            "PUT /api/v1/accounts/me/mobile-number");
    private static final List<String> PUBLIC_OPERATIONS = List.of(
            "POST /api/v1/auth/register",
            "POST /api/v1/auth/register/confirm",
            "POST /api/v1/auth/login",
            "POST /api/v1/auth/refresh",
            "POST /api/v1/auth/password-reset",
            "POST /api/v1/auth/password-reset/confirm",
            "POST /api/v1/auth/otp",
            "POST /api/v1/auth/otp/login",
            "GET /.well-known/jwks.json",
            "GET /api/v1/stores/serving",
            "GET /api/v1/deliveries/estimate",
            "GET /api/v1/categories",
            "GET /api/v1/categories/{id}/products",
            "GET /api/v1/products/search",
            "GET /api/v1/products/suggest",
            "GET /api/v1/products/{id}",
            "GET /api/v1/stores/{storeId}/availability",
            "POST /api/v1/payments/webhooks/simulated",
            "POST /api/v1/payments/webhooks/razorpay",
            "POST /api/v1/payments/webhooks/stripe");

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;

    private JsonNode docs;

    @BeforeEach
    void readDocs() throws Exception {
        docs = objectMapper.readTree(mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn().getResponse().getContentAsString());
    }

    @Test
    void apiDocsShouldBeOpenApi3WithoutAccessToken() {
        assertThat(docs.path("openapi").asText()).startsWith("3.0");
        assertThat(docs.at("/info/title").asText()).isEqualTo("Quick Commerce API");
    }

    @Test
    void swaggerUiShouldBeServedWithoutAccessToken() throws Exception {
        mockMvc.perform(get("/swagger-ui.html"))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/swagger-ui/index.html"));
        mockMvc.perform(get("/swagger-ui/index.html"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/v3/api-docs/swagger-config"))
                .andExpect(status().isOk());
    }

    @Test
    void apiDocsShouldListEveryAuthEndpointAndPublicKeySet() {
        assertThat(operations()).containsKeys(
                "POST /api/v1/auth/register",
                "POST /api/v1/auth/register/confirm",
                "POST /api/v1/auth/login",
                "POST /api/v1/auth/refresh",
                "POST /api/v1/auth/logout",
                "POST /api/v1/auth/logout-all",
                "POST /api/v1/auth/password-reset",
                "POST /api/v1/auth/password-reset/confirm",
                "POST /api/v1/auth/otp",
                "POST /api/v1/auth/otp/login",
                "POST /api/v1/accounts/me/mobile-number/code",
                "PUT /api/v1/accounts/me/mobile-number",
                "DELETE /api/v1/accounts/me/mobile-number",
                "GET /.well-known/jwks.json");
    }

    @Test
    void apiDocsShouldListStoreEndpoints() {
        assertThat(operations()).containsKeys(
                "POST /api/v1/admin/stores",
                "GET /api/v1/admin/stores/{id}",
                "GET /api/v1/stores/serving",
                "GET /api/v1/deliveries/estimate");
    }

    @Test
    void apiDocsShouldListServingStoreLocationAsTwoRequiredParameters() {
        JsonNode parameters = operations().get("GET /api/v1/stores/serving").path("parameters");

        assertThat(parameters).hasSize(2);
        for (JsonNode parameter : parameters) {
            assertThat(parameter.path("in").asText()).isEqualTo("query");
            assertThat(parameter.path("required").asBoolean()).as(parameter.path("name").asText()).isTrue();
        }
        assertThat(parameters).extracting(parameter -> parameter.path("name").asText())
                .containsExactlyInAnyOrder("latitude", "longitude");
    }

    @Test
    void apiDocsShouldListCatalogEndpoints() {
        assertThat(operations()).containsKeys(
                "POST /api/v1/admin/categories",
                "POST /api/v1/admin/products",
                "GET /api/v1/categories",
                "GET /api/v1/categories/{id}/products",
                "GET /api/v1/products/{id}");
    }

    @Test
    void apiDocsShouldListSearchEndpoints() {
        assertThat(operations()).containsKeys(
                "GET /api/v1/products/search",
                "GET /api/v1/products/suggest",
                "GET /api/v1/admin/search/index",
                "POST /api/v1/admin/search/index/rebuild");
    }

    @Test
    void apiDocsShouldListPagingAsOptionalAndSearchTextAsRequired() {
        JsonNode search = operations().get("GET /api/v1/products/search").path("parameters");
        JsonNode list = operations().get("GET /api/v1/categories/{id}/products").path("parameters");

        assertThat(search).extracting(parameter -> parameter.path("name").asText() + ":"
                        + parameter.path("in").asText() + ":" + parameter.path("required").asBoolean())
                .containsExactlyInAnyOrder("q:query:true", "storeId:query:false", "page:query:false",
                        "size:query:false");
        assertThat(list).extracting(parameter -> parameter.path("name").asText() + ":"
                        + parameter.path("in").asText() + ":" + parameter.path("required").asBoolean())
                .containsExactlyInAnyOrder("id:path:true", "page:query:false", "size:query:false");
    }

    @Test
    void apiDocsShouldListInventoryEndpointsWithoutReservationEndpoints() {
        assertThat(operations()).containsKeys(
                "POST /api/v1/admin/inventory/receipts",
                "POST /api/v1/admin/inventory/write-offs",
                "GET /api/v1/admin/inventory/stock",
                "GET /api/v1/stores/{storeId}/availability");
        assertThat(operations().keySet()).noneMatch(operation -> operation.contains("reservation"));
    }

    @Test
    void apiDocsShouldListStockAndAvailabilityParametersAsRequired() {
        JsonNode stock = operations().get("GET /api/v1/admin/inventory/stock").path("parameters");
        JsonNode availability = operations().get("GET /api/v1/stores/{storeId}/availability").path("parameters");

        assertThat(stock).extracting(parameter -> parameter.path("name").asText() + ":"
                        + parameter.path("in").asText() + ":" + parameter.path("required").asBoolean())
                .containsExactlyInAnyOrder("storeId:query:true", "productId:query:true");
        assertThat(availability).extracting(parameter -> parameter.path("name").asText() + ":"
                        + parameter.path("in").asText() + ":" + parameter.path("required").asBoolean())
                .containsExactlyInAnyOrder("storeId:path:true", "productIds:query:true");
    }

    @Test
    void apiDocsShouldListCartEndpointsWithoutAccountId() {
        assertThat(operations()).containsKeys(
                "GET /api/v1/cart",
                "DELETE /api/v1/cart",
                "PUT /api/v1/cart/items/{productId}",
                "DELETE /api/v1/cart/items/{productId}");
        JsonNode setQuantity = operations().get("PUT /api/v1/cart/items/{productId}").path("parameters");
        assertThat(setQuantity).extracting(parameter -> parameter.path("name").asText() + ":"
                        + parameter.path("in").asText() + ":" + parameter.path("required").asBoolean())
                .containsExactly("productId:path:true");
        assertThat(operations().get("GET /api/v1/cart").has("parameters")).isFalse();
        assertThat(docs.at("/components/schemas/SetItemQuantityRequest/properties").has("accountId")).isFalse();
    }

    @Test
    void apiDocsShouldListOrderEndpointsWithoutAccountId() {
        assertThat(operations()).containsKeys(
                "POST /api/v1/checkouts",
                "POST /api/v1/orders",
                "GET /api/v1/orders",
                "GET /api/v1/orders/{orderId}",
                "POST /api/v1/orders/{orderId}/cancel",
                "GET /api/v1/admin/orders",
                "POST /api/v1/admin/orders/{orderId}/status");
        assertThat(operations().get("POST /api/v1/checkouts").has("parameters")).isFalse();
        assertThat(operations().get("GET /api/v1/orders").path("parameters"))
                .extracting(parameter -> parameter.path("name").asText() + ":" + parameter.path("in").asText() + ":"
                        + parameter.path("required").asBoolean())
                .containsExactlyInAnyOrder("page:query:false", "size:query:false");
        assertThat(operations().get("GET /api/v1/admin/orders").path("parameters"))
                .extracting(parameter -> parameter.path("name").asText() + ":" + parameter.path("in").asText() + ":"
                        + parameter.path("required").asBoolean())
                .containsExactlyInAnyOrder("storeId:query:true", "status:query:true", "page:query:false",
                        "size:query:false");
        assertThat(docs.at("/components/schemas/StartCheckoutRequest/properties").has("accountId")).isFalse();
        assertThat(docs.at("/components/schemas/PlaceOrderRequest/properties").has("accountId")).isFalse();
    }

    @Test
    void apiDocsShouldListPaymentEndpointsWithoutStartPaymentPath() {
        assertThat(operations()).containsKeys(
                "POST /api/v1/payments/webhooks/simulated",
                "POST /api/v1/payments/webhooks/razorpay",
                "POST /api/v1/payments/webhooks/stripe",
                "GET /api/v1/admin/payments");
        assertThat(operations().get("GET /api/v1/admin/payments").path("parameters"))
                .extracting(parameter -> parameter.path("name").asText() + ":" + parameter.path("in").asText() + ":"
                        + parameter.path("required").asBoolean())
                .containsExactly("orderId:query:true");
        assertThat(operations().keySet()).filteredOn(operation -> operation.contains("/payments"))
                .hasSize(4);
    }

    @Test
    void apiDocsShouldNotListActuatorEndpoints() {
        assertThat(operations().keySet()).noneMatch(operation -> operation.contains("/actuator"));
    }

    @Test
    void apiDocsShouldDescribeBearerJwt() {
        JsonNode scheme = docs.at("/components/securitySchemes/bearerToken");

        assertThat(scheme.path("type").asText()).isEqualTo("http");
        assertThat(scheme.path("scheme").asText()).isEqualTo("bearer");
        assertThat(scheme.path("bearerFormat").asText()).isEqualTo("JWT");
        assertThat(docs.at("/security/0/bearerToken").isArray()).isTrue();
    }

    @Test
    void apiDocsShouldMarkOnlyPublicEndpointsWithoutToken() {
        operations().forEach((name, operation) -> {
            boolean documentedAsPublic = operation.has("security") && operation.path("security").isEmpty();
            assertThat(documentedAsPublic).as(name).isEqualTo(PUBLIC_OPERATIONS.contains(name));
        });
    }

    @Test
    void apiDocsShouldGiveEveryOperationSummaryTagAnd500() {
        operations().forEach((name, operation) -> {
            assertThat(operation.path("summary").asText()).as(name).isNotBlank();
            assertThat(operation.path("tags").isEmpty()).as(name).isFalse();
            assertThat(operation.at("/responses/500/content/application~1problem+json/schema/$ref").asText())
                    .as(name).isEqualTo("#/components/schemas/Problem");
        });
    }

    @Test
    void apiDocsWhenOperationNeedsTokenShouldList401() {
        operations().forEach((name, operation) -> {
            if (!PUBLIC_OPERATIONS.contains(name)) {
                assertThat(operation.at("/responses/401/headers/WWW-Authenticate").isMissingNode())
                        .as(name).isFalse();
            }
        });
    }

    @Test
    void apiDocsWhenOperationHasBodyShouldList400() {
        operations().forEach((name, operation) -> {
            if (operation.has("requestBody")) {
                assertThat(operation.at("/responses/400/content/application~1problem+json").isMissingNode())
                        .as(name).isFalse();
            }
        });
    }

    @Test
    void apiDocsShouldListRegisterAs202WithoutBody() {
        JsonNode accepted = operations().get("POST /api/v1/auth/register").at("/responses/202");

        assertThat(accepted.isMissingNode()).isFalse();
        assertThat(accepted.has("content")).isFalse();
    }

    @Test
    void apiDocsShouldListTokenPairForConfirmLoginAndRefresh() {
        String tokenResponse = "#/components/schemas/TokenResponse";

        assertThat(responseSchema("POST /api/v1/auth/register/confirm", "201")).isEqualTo(tokenResponse);
        assertThat(responseSchema("POST /api/v1/auth/login", "200")).isEqualTo(tokenResponse);
        assertThat(responseSchema("POST /api/v1/auth/refresh", "200")).isEqualTo(tokenResponse);
        assertThat(responseSchema("POST /api/v1/auth/otp/login", "200")).isEqualTo(tokenResponse);
        assertThat(responseSchema("POST /api/v1/auth/otp/login", "201")).isEqualTo(tokenResponse);
        assertThat(fieldNames(docs.at("/components/schemas/TokenResponse/required"))).containsExactlyInAnyOrder(
                "tokenType", "accessToken", "accessTokenExpiresAt", "refreshToken", "refreshTokenExpiresAt");
    }

    @Test
    void apiDocsShouldListErrorCodesOfEachEndpoint() {
        assertThat(operations().get("POST /api/v1/auth/register").at("/responses/409").isMissingNode()).isTrue();
        assertThat(description("POST /api/v1/auth/register", "400")).contains("WEAK_PASSWORD");
        assertThat(description("POST /api/v1/auth/register/confirm", "400")).contains("INVALID_REGISTRATION_LINK");
        assertThat(description("POST /api/v1/auth/register/confirm", "409")).contains("EMAIL_ALREADY_REGISTERED");
        assertThat(description("POST /api/v1/auth/login", "401")).contains("INVALID_CREDENTIALS");
        assertThat(description("POST /api/v1/auth/login", "403")).contains("ACCOUNT_LOCKED");
        assertThat(description("POST /api/v1/auth/refresh", "401")).contains("INVALID_REFRESH_TOKEN");
        assertThat(description("POST /api/v1/auth/otp", "400")).contains("COUNTRY_NOT_SUPPORTED");
        assertThat(description("POST /api/v1/auth/otp/login", "400")).contains("INVALID_CODE", "DISPLAY_NAME_REQUIRED");
        assertThat(description("POST /api/v1/auth/otp/login", "403")).contains("ACCOUNT_LOCKED");
        assertThat(description("POST /api/v1/accounts/me/mobile-number/code", "400")).contains("COUNTRY_NOT_SUPPORTED");
        assertThat(description("PUT /api/v1/accounts/me/mobile-number", "400")).contains("INVALID_CODE");
        assertThat(description("PUT /api/v1/accounts/me/mobile-number", "409"))
                .contains("MOBILE_NUMBER_HAS_ITS_OWN_ACCOUNT");
        assertThat(description("DELETE /api/v1/accounts/me/mobile-number", "409"))
                .contains("MOBILE_NUMBER_NEEDED_TO_LOG_IN");
        assertThat(description("POST /api/v1/auth/password-reset/confirm", "400"))
                .contains("WEAK_PASSWORD", "INVALID_PASSWORD_RESET_LINK");
        assertThat(description("POST /api/v1/auth/password-reset/confirm", "403")).contains("ACCOUNT_LOCKED");
        assertThat(operations().get("POST /api/v1/auth/password-reset").at("/responses/202").has("content")).isFalse();
        assertThat(operations().get("POST /api/v1/auth/logout").at("/responses/204").isMissingNode()).isFalse();
        assertThat(description("GET /api/v1/admin/stores/{id}", "404")).contains("STORE_NOT_FOUND");
        assertThat(operations().get("POST /api/v1/admin/stores").at("/responses/403").isMissingNode()).isFalse();
        assertThat(description("POST /api/v1/admin/categories", "409")).contains("CATEGORY_NAME_TAKEN");
        assertThat(description("POST /api/v1/admin/categories", "400"))
                .contains("UNKNOWN_PARENT_CATEGORY", "PARENT_IS_SUBCATEGORY");
        assertThat(description("POST /api/v1/admin/products", "400")).contains("UNKNOWN_CATEGORY", "PRICE_ABOVE_MRP");
        assertThat(description("GET /api/v1/categories/{id}/products", "404")).contains("CATEGORY_NOT_FOUND");
        assertThat(description("GET /api/v1/products/{id}", "404")).contains("PRODUCT_NOT_FOUND");
        assertThat(description("POST /api/v1/admin/inventory/receipts", "400"))
                .contains("UNKNOWN_STORE", "UNKNOWN_PRODUCT");
        assertThat(description("POST /api/v1/admin/inventory/write-offs", "409")).contains("NOT_ENOUGH_STOCK");
        assertThat(description("GET /api/v1/admin/inventory/stock", "404")).contains("STOCK_NOT_FOUND");
        assertThat(description("PUT /api/v1/cart/items/{productId}", "400"))
                .contains("UNKNOWN_STORE", "UNKNOWN_PRODUCT", "ABOVE_MAX_PER_ORDER");
        assertThat(description("PUT /api/v1/cart/items/{productId}", "409")).contains("CART_FULL");
        assertThat(operations().get("DELETE /api/v1/cart").at("/responses/204").isMissingNode()).isFalse();
        assertThat(description("POST /api/v1/checkouts", "409")).contains("CART_EMPTY", "STORE_CLOSED",
                "CART_FOR_ANOTHER_STORE", "NO_LONGER_SOLD", "ABOVE_MAX_PER_ORDER", "OUT_OF_STOCK",
                "CHECKOUT_IN_PROGRESS");
        assertThat(description("POST /api/v1/checkouts", "422")).contains("NOT_SERVICEABLE");
        assertThat(description("POST /api/v1/orders", "404")).contains("CHECKOUT_NOT_FOUND");
        assertThat(description("POST /api/v1/orders", "409")).contains("CHECKOUT_EXPIRED", "CHECKOUT_REPLACED");
        assertThat(operations().get("POST /api/v1/orders").at("/responses/201").isMissingNode()).isFalse();
        assertThat(operations().get("POST /api/v1/orders").at("/responses/200").isMissingNode()).isFalse();
        assertThat(description("GET /api/v1/orders/{orderId}", "404")).contains("ORDER_NOT_FOUND");
        assertThat(description("POST /api/v1/orders/{orderId}/cancel", "409")).contains("STATUS_CHANGE_NOT_ALLOWED");
        assertThat(description("POST /api/v1/admin/orders/{orderId}/status", "409"))
                .contains("STATUS_CHANGE_NOT_ALLOWED");
        assertThat(description("POST /api/v1/payments/webhooks/simulated", "401")).contains("INVALID_SIGNATURE");
        assertThat(description("POST /api/v1/payments/webhooks/simulated", "400"))
                .contains("MALFORMED_REQUEST", "VALIDATION_FAILED");
        assertThat(description("POST /api/v1/payments/webhooks/razorpay", "401")).contains("INVALID_SIGNATURE");
        assertThat(description("POST /api/v1/payments/webhooks/razorpay", "400"))
                .contains("MALFORMED_REQUEST", "VALIDATION_FAILED");
        assertThat(description("POST /api/v1/payments/webhooks/stripe", "401")).contains("INVALID_SIGNATURE");
        assertThat(description("POST /api/v1/payments/webhooks/stripe", "400"))
                .contains("MALFORMED_REQUEST", "VALIDATION_FAILED");
        assertThat(description("GET /api/v1/admin/payments", "404")).contains("PAYMENT_NOT_FOUND");
    }

    @Test
    void apiDocsWhenRateLimitedShouldList429WithRetryAfter() {
        for (String name : RATE_LIMITED_OPERATIONS) {
            JsonNode tooMany = operations().get(name).at("/responses/429");
            assertThat(tooMany.path("description").asText()).as(name).contains("TOO_MANY_ATTEMPTS");
            assertThat(tooMany.at("/headers/Retry-After/schema/type").asText()).as(name).isEqualTo("integer");
        }
    }

    @Test
    void apiDocsShouldMarkRequestFieldsRequired() {
        assertThat(fieldNames(docs.at("/components/schemas/RegisterRequest/required")))
                .containsExactlyInAnyOrder("email", "password", "displayName");
        assertThat(fieldNames(docs.at("/components/schemas/ConfirmRegistrationRequest/required")))
                .containsExactly("token");
        assertThat(fieldNames(docs.at("/components/schemas/LoginRequest/required")))
                .containsExactlyInAnyOrder("email", "password");
        assertThat(fieldNames(docs.at("/components/schemas/RefreshRequest/required")))
                .containsExactly("refreshToken");
        assertThat(fieldNames(docs.at("/components/schemas/PasswordResetRequest/required")))
                .containsExactly("email");
        assertThat(fieldNames(docs.at("/components/schemas/ConfirmPasswordResetRequest/required")))
                .containsExactlyInAnyOrder("token", "password");
        assertThat(fieldNames(docs.at("/components/schemas/SendCodeRequest/required")))
                .containsExactly("mobileNumber");
        assertThat(fieldNames(docs.at("/components/schemas/OtpLoginRequest/required")))
                .containsExactlyInAnyOrder("mobileNumber", "code");
        assertThat(fieldNames(docs.at("/components/schemas/VerifyMobileNumberRequest/required")))
                .containsExactlyInAnyOrder("mobileNumber", "code");
        assertThat(fieldNames(docs.at("/components/schemas/AddDarkStoreRequest/required"))).containsExactlyInAnyOrder(
                "name", "address", "latitude", "longitude", "serviceRadiusMeters", "timeZone", "openingHours");
        assertThat(fieldNames(docs.at("/components/schemas/OpeningHoursRequest/required")))
                .containsExactlyInAnyOrder("day", "opensAt", "closesAt");
        assertThat(fieldNames(docs.at("/components/schemas/AddCategoryRequest/required"))).containsExactly("name");
        assertThat(fieldNames(docs.at("/components/schemas/AddProductRequest/required"))).containsExactlyInAnyOrder(
                "name", "packSize", "categoryId", "mrp", "price", "maxPerOrder");
        assertThat(fieldNames(docs.at("/components/schemas/ReceiveStockRequest/required")))
                .containsExactlyInAnyOrder("storeId", "productId", "quantity");
        assertThat(fieldNames(docs.at("/components/schemas/WriteOffStockRequest/required")))
                .containsExactlyInAnyOrder("storeId", "productId", "quantity", "reason");
        assertThat(fieldNames(docs.at("/components/schemas/SetItemQuantityRequest/required")))
                .containsExactlyInAnyOrder("storeId", "quantity");
        assertThat(fieldNames(docs.at("/components/schemas/StartCheckoutRequest/required")))
                .containsExactlyInAnyOrder("address", "latitude", "longitude");
        assertThat(fieldNames(docs.at("/components/schemas/PlaceOrderRequest/required")))
                .containsExactlyInAnyOrder("checkoutId", "paymentMethod");
        assertThat(fieldNames(docs.at("/components/schemas/ChangeOrderStatusRequest/required")))
                .containsExactly("status");
        assertThat(docs.at("/components/schemas/RegisterRequest/properties/email/format").asText())
                .isEqualTo("email");
    }

    @Test
    void apiDocsShouldGiveProblemSchemaCode() {
        JsonNode problem = docs.at("/components/schemas/Problem");

        assertThat(fieldNames(problem.path("required"))).contains("code", "status");
        assertThat(problem.at("/properties/errors/items/properties").has("field")).isTrue();
    }

    @Test
    void apiDocsShouldResolveEverySchemaReference() {
        List<String> references = new ArrayList<>();
        collectReferences(docs, references);

        assertThat(references).isNotEmpty();
        assertThat(references).allSatisfy(reference -> {
            assertThat(reference).startsWith("#/components/schemas/");
            assertThat(docs.at(reference.substring(1)).isMissingNode()).as(reference).isFalse();
        });
    }

    /** Every operation in the document, keyed like "POST /api/v1/auth/login". */
    private Map<String, JsonNode> operations() {
        Map<String, JsonNode> operations = new TreeMap<>();
        docs.path("paths").fields().forEachRemaining(path -> path.getValue().fields().forEachRemaining(
                method -> operations.put(method.getKey().toUpperCase() + " " + path.getKey(), method.getValue())));
        return operations;
    }

    private String responseSchema(String operation, String status) {
        return operations().get(operation)
                .at("/responses/" + status + "/content/application~1json/schema/$ref").asText();
    }

    private String description(String operation, String status) {
        return operations().get(operation).at("/responses/" + status + "/description").asText();
    }

    private static List<String> fieldNames(JsonNode array) {
        List<String> names = new ArrayList<>();
        array.forEach(name -> names.add(name.asText()));
        return names;
    }

    private static void collectReferences(JsonNode node, List<String> references) {
        if (node.isObject()) {
            node.fields().forEachRemaining(field -> {
                if (field.getKey().equals("$ref")) {
                    references.add(field.getValue().asText());
                } else {
                    collectReferences(field.getValue(), references);
                }
            });
        } else if (node.isArray()) {
            node.forEach(child -> collectReferences(child, references));
        }
    }
}