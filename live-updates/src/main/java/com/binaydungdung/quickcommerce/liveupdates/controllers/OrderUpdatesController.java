package com.binaydungdung.quickcommerce.liveupdates.controllers;

import com.binaydungdung.quickcommerce.delivery.api.DeliveryTrackingService;
import com.binaydungdung.quickcommerce.delivery.configs.ConditionalOnTrackingEnabled;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.liveupdates.services.LiveStream;
import com.binaydungdung.quickcommerce.liveupdates.services.LiveStreams;
import com.binaydungdung.quickcommerce.liveupdates.services.OpenFailure;
import com.binaydungdung.quickcommerce.liveupdates.services.OrderSnapshot;
import com.binaydungdung.quickcommerce.liveupdates.services.OrderView;
import com.binaydungdung.quickcommerce.liveupdates.services.StreamKind;
import com.binaydungdung.quickcommerce.ordering.api.OrderId;
import com.binaydungdung.quickcommerce.ordering.api.OrderProgress;
import com.binaydungdung.quickcommerce.ordering.api.OrderProgressService;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.shared.web.ApiDocs;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * For customers, under the order paths the server's security rules keep for them. A customer follows only their own
 * orders. It runs with live tracking, on the tracking server when that runs on its own.
 */
@RestController
@ConditionalOnTrackingEnabled
@Tag(name = "Orders")
public class OrderUpdatesController {

    public static final String PATH = "/api/v1/orders/{orderId}/updates";

    private final LiveStreams streams;
    private final OrderProgressService orders;
    private final DeliveryTrackingService deliveries;

    public OrderUpdatesController(LiveStreams streams, OrderProgressService orders,
                                  DeliveryTrackingService deliveries) {
        this.streams = streams;
        this.orders = orders;
        this.deliveries = deliveries;
    }

    @GetMapping(PATH)
    @Operation(summary = "Follow an order live",
        description = """
            A stream of server-sent events. It starts with the order as it is now, and its delivery once it is packed,
            then sends each change as it happens:
            - order: the order's status and every step so far
            - delivery: the delivery's status and times, once the order is packed
            - rider-location: where the rider is, while they have the order picked up, about every few seconds
            - end: the order is DELIVERED or CANCELLED; the stream ends after it
            - reconnect: the stream is about to end (access token expiring, server stopping or the stream's time up);
              reconnect, with a new access token if it expired
            Each event's data is JSON, and its id is the stream's position. A client that reconnects with the position
            of a finished order as Last-Event-ID gets 204, which tells EventSource to stop. Browsers' EventSource
            cannot send an access token, so web apps read the stream with fetch.""")
    @ApiResponse(responseCode = "200", description = "The stream",
        content = @Content(mediaType = MediaType.TEXT_EVENT_STREAM_VALUE))
    @ApiResponse(responseCode = "204", description = "The order is finished and the caller has seen its end",
        content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller is not a customer", content = @Content)
    @ApiResponse(responseCode = "404", description = "ORDER_NOT_FOUND: no such order of the caller's",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "429", description = "TOO_MANY_STREAMS: the caller has too many streams open",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "503", description = "LIVE_UPDATES_NOT_READY or LIVE_UPDATES_FULL, with Retry-After",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<SseEmitter> orderUpdates(Authentication caller, @PathVariable UUID orderId,
                                          @RequestHeader(name = StreamResponses.LAST_EVENT_ID, required = false)
                                          String lastEventId) {
        AccountId customer = new AccountId(UUID.fromString(caller.getName()));
        Result<LiveStream, OpenFailure> opened = streams.open(StreamKind.ORDER, customer.value(),
                Set.of(LiveStreams.orderKey(orderId)), new OrderView(orderId),
                StreamResponses.tokenExpiresAt(caller));
        if (opened instanceof Result.Failure<LiveStream, OpenFailure> failure) {
            throw StreamResponses.refused(failure.reason());
        }
        LiveStream stream = ((Result.Success<LiveStream, OpenFailure>) opened).value();
        // Read after the stream listens, so a change made meanwhile is in the snapshot or comes after it
        Optional<OrderProgress> order = orders.findProgress(new OrderId(orderId))
                .filter(progress -> progress.customerId().equals(customer));
        if (order.isEmpty()) {
            stream.discard();
            throw StreamResponses.problem(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "There is no order with this id",
                    false);
        }
        OrderSnapshot snapshot = new OrderSnapshot(order.get(),
                deliveries.trackDelivery(customer, new OrderId(orderId)).orElse(null));
        if (OrderView.isFinished(snapshot) && OrderView.positionOf(snapshot).equals(lastEventId)) {
            stream.discard();
            return ResponseEntity.noContent().build();
        }
        stream.start(List.of(snapshot));
        return StreamResponses.stream(stream);
    }
}
