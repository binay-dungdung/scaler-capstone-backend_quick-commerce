package com.binaydungdung.quickcommerce.configs;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.headers.Header;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;

import java.util.List;

/**
 * The parts of the OpenAPI document that are the same for every module. Every operation needs an access token
 * unless its controller marks it public with an empty {@code @SecurityRequirements}, which matches
 * {@link SecurityConfiguration}: a new endpoint is documented as protected until someone opens it on purpose.
 * The "Problem" schema is the error body every module returns; controllers point to it by name. Responses
 * that any operation can give (500, 401 when a token is needed, 400 when it takes a body) are added here, so
 * controllers list only the answers that are specific to them.
 */
@Configuration
public class OpenApiConfiguration {

    static final String BEARER_TOKEN = "bearerToken";
    static final String PROBLEM_SCHEMA = "Problem";
    static final String PROBLEM_JSON = "application/problem+json";

    @Bean
    OpenAPI quickCommerceApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Quick Commerce API")
                        .version("v1")
                        .description("""
                                Every error body is an RFC 9457 problem with a stable `code` field that clients \
                                can switch on. Get an access token from register or login and send it as \
                                `Authorization: Bearer <token>`."""))
                .components(new Components()
                        .addSecuritySchemes(BEARER_TOKEN, new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")
                                .description("Access token from register, login or refresh. Valid for 15 minutes."))
                        .addSchemas(PROBLEM_SCHEMA, problemSchema()))
                .addSecurityItem(new SecurityRequirement().addList(BEARER_TOKEN));
    }

    @Bean
    OpenApiCustomizer commonErrorResponses() {
        return openApi -> {
            if (openApi.getPaths() == null) {
                return;
            }
            openApi.getPaths().values().forEach(path -> path.readOperations().forEach(operation -> {
                ApiResponses responses = operation.getResponses();
                if (needsAccessToken(operation)) {
                    responses.putIfAbsent("401", new ApiResponse()
                            .description("The access token is missing, invalid or expired, or its session has ended")
                            .addHeaderObject(HttpHeaders.WWW_AUTHENTICATE, new Header()
                                    .description("Bearer, with the reason when a token was sent")
                                    .schema(new StringSchema())));
                }
                if (operation.getRequestBody() != null) {
                    responses.putIfAbsent("400", problem("VALIDATION_FAILED or MALFORMED_REQUEST"));
                }
                responses.putIfAbsent("500", problem("INTERNAL_ERROR: a bug on our side, details are only in the log"));
            }));
        };
    }

    /** No security list on the operation means it inherits the document's: a bearer token. */
    private static boolean needsAccessToken(Operation operation) {
        return operation.getSecurity() == null || !operation.getSecurity().isEmpty();
    }

    private static ApiResponse problem(String description) {
        return new ApiResponse()
                .description(description)
                .content(new Content().addMediaType(PROBLEM_JSON,
                        new MediaType().schema(new Schema<>().$ref("#/components/schemas/" + PROBLEM_SCHEMA))));
    }

    private static Schema<?> problemSchema() {
        Schema<?> fieldProblem = new ObjectSchema()
                .addProperty("field", new StringSchema().example("email"))
                .addProperty("message", new StringSchema().example("must be a well-formed email address"));
        fieldProblem.setRequired(List.of("field", "message"));

        Schema<?> problem = new ObjectSchema()
                .description("RFC 9457 problem details")
                .addProperty("type", new StringSchema().example("about:blank"))
                .addProperty("title", new StringSchema().example("Bad Request"))
                .addProperty("status", new IntegerSchema().example(400))
                .addProperty("detail", new StringSchema().example("Some fields are missing or invalid"))
                .addProperty("instance", new StringSchema().example("/api/v1/auth/register"))
                .addProperty("code", new StringSchema()
                        .description("Stable error code that clients can switch on")
                        .example("VALIDATION_FAILED"))
                .addProperty("errors", new ArraySchema()
                        .items(fieldProblem)
                        .description("Only with VALIDATION_FAILED: one entry per invalid field. Rejected values "
                                + "are never sent back."));
        problem.setRequired(List.of("type", "title", "status", "code"));
        return problem;
    }
}