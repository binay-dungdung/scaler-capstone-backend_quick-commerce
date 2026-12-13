package com.binaydungdung.quickcommerce.messaging.controllers;

import com.binaydungdung.quickcommerce.messaging.api.DeadLetterDetails;
import com.binaydungdung.quickcommerce.messaging.api.DeadLetterPage;
import com.binaydungdung.quickcommerce.messaging.api.DeadLetterService;
import com.binaydungdung.quickcommerce.messaging.api.ReplayFailure;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.security.Principal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Security filters are off here; the server's tests check that only platform admins get in. */
@WebMvcTest(AdminDeadLetterController.class)
@AutoConfigureMockMvc(addFilters = false)
class AdminDeadLetterControllerTest {

    private static final UUID ID = UUID.fromString("1b2c3d4e-5f6a-4b7c-8d9e-0f1a2b3c4d5e");
    private static final UUID ADMIN = UUID.fromString("4c2f8d61-0b6e-4a8e-9a57-2f0d3c8b1e01");
    private static final Principal CALLER = ADMIN::toString;
    private static final Instant FAILED_AT = Instant.parse("2026-12-12T10:00:00Z");
    private static final DeadLetterDetails WAITING = new DeadLetterDetails(ID, "order-emails",
            "ordering.order-events", 2, 1042, "9d8c7b6a-5f4e-4d3c-8b2a-1f0e9d8c7b6a",
            UUID.fromString("5e4d3c2b-1a09-4f8e-9d7c-6b5a4f3e2d1c"), "OrderStatusChanged", "{\"orderId\": \"x\"}",
            "Listener failed", FAILED_AT, null, null);
    private static final DeadLetterDetails REPLAYED = new DeadLetterDetails(ID, WAITING.consumer(), WAITING.topic(),
            WAITING.partition(), WAITING.offset(), WAITING.key(), WAITING.eventId(), WAITING.eventType(),
            WAITING.payload(), WAITING.error(), FAILED_AT, FAILED_AT.plusSeconds(60), ADMIN);

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private DeadLetterService deadLetters;

    @Test
    void listWaitingShouldReturnOnePageAtATime() throws Exception {
        when(deadLetters.listWaiting(0, 20)).thenReturn(new DeadLetterPage(List.of(WAITING), 0, 20, false));
        when(deadLetters.listWaiting(2, 5)).thenReturn(new DeadLetterPage(List.of(), 2, 5, false));

        mockMvc.perform(get(AdminDeadLetterController.PATH))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.deadLetters[0].id").value(ID.toString()))
                .andExpect(jsonPath("$.deadLetters[0].consumer").value("order-emails"))
                .andExpect(jsonPath("$.deadLetters[0].topic").value("ordering.order-events"))
                .andExpect(jsonPath("$.deadLetters[0].partition").value(2))
                .andExpect(jsonPath("$.deadLetters[0].offset").value(1042))
                .andExpect(jsonPath("$.deadLetters[0].eventType").value("OrderStatusChanged"))
                .andExpect(jsonPath("$.deadLetters[0].payload").value("{\"orderId\": \"x\"}"))
                .andExpect(jsonPath("$.deadLetters[0].error").value("Listener failed"))
                .andExpect(jsonPath("$.deadLetters[0].replayedAt").doesNotExist())
                .andExpect(jsonPath("$.hasMore").value(false));
        mockMvc.perform(get(AdminDeadLetterController.PATH).param("page", "2").param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(2));
        mockMvc.perform(get(AdminDeadLetterController.PATH).param("size", "51"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void getDeadLetterShouldReturnItAndWhenUnknownShouldReturn404() throws Exception {
        when(deadLetters.find(ID)).thenReturn(Optional.of(WAITING));

        mockMvc.perform(get(AdminDeadLetterController.PATH + "/{id}", ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.key").value("9d8c7b6a-5f4e-4d3c-8b2a-1f0e9d8c7b6a"));
        mockMvc.perform(get(AdminDeadLetterController.PATH + "/{id}", UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("DEAD_LETTER_NOT_FOUND"));
    }

    @Test
    void replayShouldSendAgainAsCaller() throws Exception {
        when(deadLetters.replay(ID, ADMIN)).thenReturn(Result.success(REPLAYED));

        mockMvc.perform(post(AdminDeadLetterController.PATH + "/{id}/replay", ID).principal(CALLER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayedAt").value("2026-12-12T10:01:00Z"))
                .andExpect(jsonPath("$.replayedBy").value(ADMIN.toString()));
    }

    @Test
    void replayWhenItCannotBeSentShouldSayWhy() throws Exception {
        UUID unknown = UUID.randomUUID();
        UUID busy = UUID.randomUUID();
        when(deadLetters.replay(ID, ADMIN)).thenReturn(Result.failure(
                new ReplayFailure.AlreadyReplayed(ID, FAILED_AT.plusSeconds(60))));
        when(deadLetters.replay(unknown, ADMIN)).thenReturn(Result.failure(new ReplayFailure.NotFound(unknown)));
        when(deadLetters.replay(busy, ADMIN)).thenReturn(Result.failure(new ReplayFailure.KafkaUnavailable(busy)));

        mockMvc.perform(post(AdminDeadLetterController.PATH + "/{id}/replay", ID).principal(CALLER))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DEAD_LETTER_ALREADY_REPLAYED"));
        mockMvc.perform(post(AdminDeadLetterController.PATH + "/{id}/replay", unknown).principal(CALLER))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("DEAD_LETTER_NOT_FOUND"));
        mockMvc.perform(post(AdminDeadLetterController.PATH + "/{id}/replay", busy).principal(CALLER))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "5"))
                .andExpect(jsonPath("$.code").value("KAFKA_UNAVAILABLE"));
    }

    @Test
    void replayWhenIdIsNotUuidShouldReturn400() throws Exception {
        mockMvc.perform(post(AdminDeadLetterController.PATH + "/{id}/replay", "nope").principal(CALLER))
                .andExpect(status().isBadRequest());

        verify(deadLetters, never()).replay(any(), any());
    }
}
