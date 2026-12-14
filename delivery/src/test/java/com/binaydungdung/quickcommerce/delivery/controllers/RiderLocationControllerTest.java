package com.binaydungdung.quickcommerce.delivery.controllers;

import com.binaydungdung.quickcommerce.delivery.api.RiderLocationService;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.shared.domain.geo.GeoPoint;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.security.Principal;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Request mapping and validation. The RIDER role is checked by the server's security rules. */
@WebMvcTest(RiderLocationController.class)
@AutoConfigureMockMvc(addFilters = false)
class RiderLocationControllerTest {

    private static final AccountId BINAY = new AccountId(UUID.fromString("5d6e7f80-91a2-4b3c-8d4e-5f6a7b8c9d01"));
    private static final Principal CALLER = BINAY.value()::toString;

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private RiderLocationService locationService;

    @Test
    void recordLocationShouldShareLocationOrSayCallerIsNotRider() throws Exception {
        when(locationService.shareLocation(BINAY, new GeoPoint(12.9352, 77.6245))).thenReturn(true);

        location("{\"latitude\": 12.9352, \"longitude\": 77.6245}").andExpect(status().isNoContent());
        verify(locationService).shareLocation(BINAY, new GeoPoint(12.9352, 77.6245));

        when(locationService.shareLocation(BINAY, new GeoPoint(12.9, 77.6))).thenReturn(false);
        location("{\"latitude\": 12.9, \"longitude\": 77.6}").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RIDER_NOT_FOUND"));
    }

    @Test
    void recordLocationWhenLocationIsInvalidShouldReturn400() throws Exception {
        location("{\"latitude\": 91, \"longitude\": 77.6}").andExpect(status().isBadRequest());
        location("{\"latitude\": 12.9, \"longitude\": -181}").andExpect(status().isBadRequest());
        location("{\"latitude\": 12.9}").andExpect(status().isBadRequest());

        verify(locationService, never()).shareLocation(any(), any());
    }

    private ResultActions location(String body) throws Exception {
        return mockMvc.perform(post("/api/v1/riders/me/location").principal(CALLER)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }
}
