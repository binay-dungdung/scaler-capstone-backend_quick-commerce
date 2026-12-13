package com.binaydungdung.quickcommerce.payment.gateways;

import com.binaydungdung.quickcommerce.payment.api.RefundId;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Our refund id and round, which go to the gateway with every refund, in Razorpay's notes or Stripe's metadata, and
 * come back in the gateway's refund events. They are how an event finds its refund, and how an event about a refund
 * that failed is told apart from one about the same refund sent again.
 */
public record RefundReference(RefundId refundId, int round) {

    public static final String REFUND_ID_KEY = "refund_id";
    public static final String ROUND_KEY = "refund_round";

    public RefundReference {
        Objects.requireNonNull(refundId, "refundId must not be null");
        if (round < 1) {
            throw new IllegalArgumentException("round must be at least 1, was " + round);
        }
    }

    /**
     * The reference in a refund's notes or metadata, or empty for a refund we did not make, such as one made in the
     * gateway's dashboard. Throws IllegalArgumentException when the values are there but are not ours.
     */
    public static Optional<RefundReference> read(Map<String, String> notes) {
        String refundId = notes == null ? null : notes.get(REFUND_ID_KEY);
        if (refundId == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(new RefundReference(new RefundId(UUID.fromString(refundId)),
                    Integer.parseInt(String.valueOf(notes.get(ROUND_KEY)))));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(REFUND_ID_KEY + " and " + ROUND_KEY + " must be a refund id and a round",
                    e);
        }
    }

    public Map<String, String> asNotes() {
        return Map.of(REFUND_ID_KEY, refundId.value().toString(), ROUND_KEY, String.valueOf(round));
    }

    /**
     * The same for every call that sends this round of the refund, so a call that timed out can be made again without
     * refunding twice, and new for the next round, so a refund sent again is a new refund at the gateway.
     */
    public String idempotencyKey() {
        return "refund-" + refundId.value() + "-" + round;
    }
}
