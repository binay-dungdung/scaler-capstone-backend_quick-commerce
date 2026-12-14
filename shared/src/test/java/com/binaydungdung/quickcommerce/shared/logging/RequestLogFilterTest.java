package com.binaydungdung.quickcommerce.shared.logging;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.event.KeyValuePair;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class RequestLogFilterTest {

    private final RequestLogFilter filter = new RequestLogFilter();
    private final ListAppender<ILoggingEvent> lines = new ListAppender<>();
    private final Logger accessLog = (Logger) LoggerFactory.getLogger("http.access");

    @BeforeEach
    void setUp() {
        lines.start();
        accessLog.addAppender(lines);
    }

    @AfterEach
    void tearDown() {
        accessLog.detachAppender(lines);
    }

    @Test
    void doFilterShouldLogMethodPathStatusAndTimeAsMessageAndFields() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/orders");
        request.setQueryString("page=2");
        request.setAttribute(UserLogFilter.ACCOUNT_ID_ATTRIBUTE, "4c2f8d61-0b6e-4a8e-9a57-2f0d3c8b1e01");
        MockHttpServletResponse response = new MockHttpServletResponse();
        response.setStatus(200);

        filter.doFilter(request, response, new MockFilterChain());

        assertThat(lines.list).singleElement().satisfies(line -> {
            assertThat(line.getFormattedMessage()).matches("GET /api/v1/orders 200 \\d+ ms");
            Map<String, Object> fields = fields(line);
            assertThat(fields).containsEntry("http.request.method", "GET")
                    .containsEntry("url.path", "/api/v1/orders")
                    .containsEntry("http.response.status_code", 200)
                    .containsEntry("user.id", "4c2f8d61-0b6e-4a8e-9a57-2f0d3c8b1e01")
                    .containsKey("event.duration");
            assertThat(line.getFormattedMessage()).doesNotContain("page=2");
        });
    }

    @Test
    void doFilterWhenCallerIsAnonymousShouldLeaveOutUserId() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        MockHttpServletResponse response = new MockHttpServletResponse();
        response.setStatus(401);

        filter.doFilter(request, response, new MockFilterChain());

        assertThat(lines.list).singleElement().satisfies(line -> {
            assertThat(line.getFormattedMessage()).startsWith("POST /api/v1/auth/login 401 ");
            assertThat(fields(line)).doesNotContainKey("user.id");
        });
    }

    @Test
    void doFilterWhenActuatorIsCalledShouldNotLog() throws Exception {
        filter.doFilter(new MockHttpServletRequest("GET", "/actuator/health"), new MockHttpServletResponse(),
                new MockFilterChain());

        assertThat(lines.list).isEmpty();
    }

    private static Map<String, Object> fields(ILoggingEvent line) {
        Map<String, Object> fields = new HashMap<>();
        if (line.getKeyValuePairs() != null) {
            for (KeyValuePair pair : line.getKeyValuePairs()) {
                fields.put(pair.key, pair.value);
            }
        }
        return fields;
    }
}
