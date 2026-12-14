package com.binaydungdung.quickcommerce.liveupdates.controllers;

import com.binaydungdung.quickcommerce.delivery.api.DeliveryTrackingService;
import com.binaydungdung.quickcommerce.delivery.configs.ConditionalOnTrackingEnabled;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.liveupdates.services.LiveStream;
import com.binaydungdung.quickcommerce.liveupdates.services.LiveStreams;
import com.binaydungdung.quickcommerce.liveupdates.services.OpenFailure;
import com.binaydungdung.quickcommerce.liveupdates.services.RiderSnapshot;
import com.binaydungdung.quickcommerce.liveupdates.services.RiderView;
import com.binaydungdung.quickcommerce.liveupdates.services.StreamKind;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.shared.web.ApiDocs;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/** For riders, under the rider paths the server's security rules keep for them. It runs with live tracking. */
@RestController
@ConditionalOnTrackingEnabled
@Tag(name = "Riders")
public class RiderUpdatesController {

    public static final String PATH = "/api/v1/riders/me/updates";

    private final LiveStreams streams;
    private final DeliveryTrackingService deliveries;

    public RiderUpdatesController(LiveStreams streams, DeliveryTrackingService deliveries) {
        this.streams = streams;
        this.deliveries = deliveries;
    }

    @GetMapping(PATH)
    @Operation(summary = "Wait for orders live",
        description = """
            A stream of server-sent events for the rider's app, open while they are on a shift. It starts with the
            order the rider has now, then sends a current-delivery event each time that changes: given an order,
            picked up, delivered, or given back. delivery is null when the rider has no order. The app reads the
            order's address and items from the rider delivery endpoint when a new order comes. A reconnect event says
            the stream is about to end; reconnect, with a new access token if it expired.""")
    @ApiResponse(responseCode = "200", description = "The stream",
        content = @Content(mediaType = MediaType.TEXT_EVENT_STREAM_VALUE))
    @ApiResponse(responseCode = "403", description = "The caller does not have the RIDER role", content = @Content)
    @ApiResponse(responseCode = "429", description = "TOO_MANY_STREAMS: the caller has too many streams open",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "503", description = "LIVE_UPDATES_NOT_READY or LIVE_UPDATES_FULL, with Retry-After",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<SseEmitter> riderUpdates(Authentication caller) {
        AccountId rider = new AccountId(UUID.fromString(caller.getName()));
        Result<LiveStream, OpenFailure> opened = streams.open(StreamKind.RIDER, rider.value(),
                Set.of(LiveStreams.riderKey(rider.value())), new RiderView(rider.value()),
                StreamResponses.tokenExpiresAt(caller));
        if (opened instanceof Result.Failure<LiveStream, OpenFailure> failure) {
            throw StreamResponses.refused(failure.reason());
        }
        LiveStream stream = ((Result.Success<LiveStream, OpenFailure>) opened).value();
        stream.start(List.of(new RiderSnapshot(deliveries.findRiderDelivery(rider).orElse(null))));
        return StreamResponses.stream(stream);
    }
}
