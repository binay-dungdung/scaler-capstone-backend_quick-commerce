package com.binaydungdung.quickcommerce.liveupdates.controllers;

import com.binaydungdung.quickcommerce.delivery.configs.ConditionalOnTrackingEnabled;
import com.binaydungdung.quickcommerce.liveupdates.services.LiveStream;
import com.binaydungdung.quickcommerce.liveupdates.services.LiveStreams;
import com.binaydungdung.quickcommerce.liveupdates.services.OpenFailure;
import com.binaydungdung.quickcommerce.liveupdates.services.StoreOrdersView;
import com.binaydungdung.quickcommerce.liveupdates.services.StreamKind;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.shared.web.ApiDocs;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreAccessService;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreStaff;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * For store operators of the store and platform admins, under the store order paths the server's security rules keep
 * for them. It runs with live tracking.
 */
@RestController
@ConditionalOnTrackingEnabled
@Tag(name = "Orders admin")
public class StoreOrderUpdatesController {

    public static final String PATH = "/api/v1/admin/orders/updates";

    private final LiveStreams streams;
    private final StoreAccessService storeAccess;

    public StoreOrderUpdatesController(LiveStreams streams, StoreAccessService storeAccess) {
        this.streams = streams;
        this.storeAccess = storeAccess;
    }

    @GetMapping(PATH)
    @Operation(summary = "Follow a store's orders live",
        description = """
            A stream of server-sent events for the store's dashboard:
            - order: an order of the store was placed or moved, with how many changes it has had
            - delivery: one of its deliveries started, was given to a rider or back, was picked up or delivered, with
              its version
            - reconnect: the stream is about to end; reconnect, with a new access token if it expired
            The stream has no snapshot. Open it first, then load the order and delivery lists, and for each order keep
            whichever is newer: more changes, or a higher delivery version.""")
    @ApiResponse(responseCode = "200", description = "The stream",
        content = @Content(mediaType = MediaType.TEXT_EVENT_STREAM_VALUE))
    @ApiResponse(responseCode = "403", description = "STORE_NOT_RUN_BY_CALLER, or the caller is not store staff",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "429", description = "TOO_MANY_STREAMS: the caller has too many streams open",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "503", description = "LIVE_UPDATES_NOT_READY or LIVE_UPDATES_FULL, with Retry-After",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<SseEmitter> storeOrderUpdates(Authentication caller, @RequestParam UUID storeId,
                                               HttpServletRequest http) {
        StoreStaff staff = StoreStaff.of(http);
        if (!storeAccess.runsStore(staff, new StoreId(storeId))) {
            throw StreamResponses.problem(HttpStatus.FORBIDDEN, "STORE_NOT_RUN_BY_CALLER", "You do not run this store",
                    false);
        }
        Result<LiveStream, OpenFailure> opened = streams.open(StreamKind.STORE_ORDERS, staff.accountId().value(),
                Set.of(LiveStreams.storeKey(storeId)), new StoreOrdersView(storeId),
                StreamResponses.tokenExpiresAt(caller));
        if (opened instanceof Result.Failure<LiveStream, OpenFailure> failure) {
            throw StreamResponses.refused(failure.reason());
        }
        LiveStream stream = ((Result.Success<LiveStream, OpenFailure>) opened).value();
        stream.start(List.of());
        return StreamResponses.stream(stream);
    }
}
