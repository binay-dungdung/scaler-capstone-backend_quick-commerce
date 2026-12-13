package com.binaydungdung.quickcommerce.shared.web;

/**
 * Names shared by the OpenAPI annotations on every module's controllers. The "Problem" schema itself is defined once
 * for the whole app by the server, because every module returns the same error body.
 */
public final class ApiDocs {

    public static final String PROBLEM_JSON = "application/problem+json";
    public static final String PROBLEM = "#/components/schemas/Problem";

    private ApiDocs() {
    }
}
