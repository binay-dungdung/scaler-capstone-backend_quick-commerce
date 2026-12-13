package com.binaydungdung.quickcommerce.messaging.dtos;

import com.binaydungdung.quickcommerce.messaging.api.DeadLetterDetails;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public record DeadLetterResponse(
        @Schema(requiredMode = REQUIRED) UUID id,
        @Schema(requiredMode = REQUIRED, example = "order-emails", description = "The consumer that gave up")
        String consumer,
        @Schema(requiredMode = REQUIRED, example = "ordering.order-events",
                description = "The topic it was first read from, and where it is sent again")
        String topic,
        @Schema(requiredMode = REQUIRED, example = "2") int partition,
        @Schema(requiredMode = REQUIRED, example = "1042") long offset,
        @Schema(example = "9d8c7b6a-5f4e-4d3c-8b2a-1f0e9d8c7b6a") String key,
        UUID eventId,
        @Schema(example = "OrderStatusChanged") String eventType,
        @Schema(requiredMode = REQUIRED, description = "The message value as it was, usually the event's JSON")
        String payload,
        @Schema(requiredMode = REQUIRED, description = "Why the last try failed") String error,
        @Schema(requiredMode = REQUIRED) Instant failedAt,
        Instant replayedAt,
        UUID replayedBy
) {

    public static DeadLetterResponse of(DeadLetterDetails deadLetter) {
        return new DeadLetterResponse(deadLetter.id(), deadLetter.consumer(), deadLetter.topic(),
                deadLetter.partition(), deadLetter.offset(), deadLetter.key(), deadLetter.eventId(),
                deadLetter.eventType(), deadLetter.payload(), deadLetter.error(), deadLetter.failedAt(),
                deadLetter.replayedAt(), deadLetter.replayedBy());
    }
}
