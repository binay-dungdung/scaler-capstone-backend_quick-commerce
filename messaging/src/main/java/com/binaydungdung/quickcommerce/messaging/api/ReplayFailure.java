package com.binaydungdung.quickcommerce.messaging.api;

import java.time.Instant;
import java.util.UUID;

public sealed interface ReplayFailure {

    record NotFound(UUID deadLetterId) implements ReplayFailure {
    }

    /** A message is sent again once; consumers skip events they already handled, so twice would add nothing. */
    record AlreadyReplayed(UUID deadLetterId, Instant replayedAt) implements ReplayFailure {
    }

    /** Kafka did not take the message in time; nothing was changed, so it can be tried again. */
    record KafkaUnavailable(UUID deadLetterId) implements ReplayFailure {
    }
}
