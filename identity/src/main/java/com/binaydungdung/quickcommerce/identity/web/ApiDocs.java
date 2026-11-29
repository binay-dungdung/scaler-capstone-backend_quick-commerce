package com.binaydungdung.quickcommerce.identity.web;

/**
 * Names shared by the OpenAPI annotations on this module's controllers. The "Problem" schema itself is defined once
 * for the whole app by the server, because every module returns the same error body.
 */
final class ApiDocs {

    static final String PROBLEM_JSON = "application/problem+json";
    static final String PROBLEM = "#/components/schemas/Problem";

    private ApiDocs() {
    }
}