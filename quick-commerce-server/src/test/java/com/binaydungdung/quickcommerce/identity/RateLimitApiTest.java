package com.binaydungdung.quickcommerce.identity;

import com.binaydungdung.quickcommerce.support.ServerTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Uses the limits from application.yml: 10 logins per email per 15 minutes, 5 registers per email, 60 refreshes per IP. */
class RateLimitApiTest extends ServerTestBase {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void loginWhenEleventhForOneEmailShouldReturn429WhateverIpOrCase() throws Exception {
        for (int i = 0; i < 10; i++) {
            login("binay+limit-login@example.com", "198.51.100." + i).andExpect(status().isUnauthorized());
        }

        login("Binay+Limit-Login@Example.com", "203.0.113.200")
                .andExpect(status().isTooManyRequests())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("TOO_MANY_ATTEMPTS"))
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, matchesPattern("[1-9][0-9]*")));
        login("binay+limit-other@example.com", "203.0.113.200").andExpect(status().isUnauthorized());
    }

    @Test
    void registerWhenSixthForOneEmailShouldReturn429() throws Exception {
        for (int i = 0; i < 5; i++) {
            startRegistration("binay+limit-register@example.com", "long-enough", "Binay")
                    .andExpect(status().isAccepted());
        }

        startRegistration("Binay+Limit-Register@Example.com", "long-enough", "Binay")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("TOO_MANY_ATTEMPTS"));
        assertThat(emailsSentTo("binay+limit-register@example.com")).hasSize(5);
    }

    @Test
    void refreshWhenOverIpLimitShouldReturn429() throws Exception {
        for (int i = 0; i < 60; i++) {
            refresh("203.0.113.61").andExpect(status().isUnauthorized());
        }

        refresh("203.0.113.61").andExpect(status().isTooManyRequests());
        refresh("203.0.113.62").andExpect(status().isUnauthorized());
    }

    private ResultActions login(String email, String ip) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"not-the-password\"}")
                .with(from(ip)));
    }

    private ResultActions refresh(String ip) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"made-up-token\"}")
                .with(from(ip)));
    }

    private static RequestPostProcessor from(String ip) {
        return request -> {
            request.setRemoteAddr(ip);
            return request;
        };
    }
}