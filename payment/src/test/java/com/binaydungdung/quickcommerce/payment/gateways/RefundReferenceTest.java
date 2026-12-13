package com.binaydungdung.quickcommerce.payment.gateways;

import com.binaydungdung.quickcommerce.payment.api.RefundId;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RefundReferenceTest {

    private static final RefundId REFUND_ID = new RefundId(UUID.fromString("1b2c3d4e-5f6a-4b7c-8d9e-0f1a2b3c4d5e"));

    @Test
    void theReferenceGoesToTheGatewayAsNotesAndComesBackTheSame() {
        RefundReference reference = new RefundReference(REFUND_ID, 2);

        assertThat(reference.asNotes()).containsExactlyInAnyOrderEntriesOf(Map.of(
                "refund_id", "1b2c3d4e-5f6a-4b7c-8d9e-0f1a2b3c4d5e", "refund_round", "2"));
        assertThat(RefundReference.read(reference.asNotes())).contains(reference);
    }

    @Test
    void eachRoundHasItsOwnIdempotencyKey() {
        assertThat(new RefundReference(REFUND_ID, 1).idempotencyKey())
                .isEqualTo("refund-1b2c3d4e-5f6a-4b7c-8d9e-0f1a2b3c4d5e-1");
        assertThat(new RefundReference(REFUND_ID, 2).idempotencyKey())
                .isNotEqualTo(new RefundReference(REFUND_ID, 1).idempotencyKey());
    }

    @Test
    void notesWithoutOurRefundIdAreNotOursAndBrokenOnesAreRefused() {
        assertThat(RefundReference.read(Map.of())).isEmpty();
        assertThat(RefundReference.read(null)).isEmpty();
        assertThat(RefundReference.read(Map.of("comment", "made in the dashboard"))).isEmpty();
        assertThatThrownBy(() -> RefundReference.read(Map.of("refund_id", "not-a-uuid", "refund_round", "1")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RefundReference.read(Map.of("refund_id", REFUND_ID.value().toString())))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RefundReference(REFUND_ID, 0)).isInstanceOf(IllegalArgumentException.class);
    }
}
