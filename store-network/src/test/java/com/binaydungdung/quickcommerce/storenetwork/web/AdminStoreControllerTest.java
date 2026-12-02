package com.binaydungdung.quickcommerce.storenetwork.web;

import com.binaydungdung.quickcommerce.storenetwork.api.AddDarkStoreCommand;
import com.binaydungdung.quickcommerce.storenetwork.api.DarkStoreDetails;
import com.binaydungdung.quickcommerce.storenetwork.api.OpeningHours;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreNetworkService;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.storenetwork.TestStores.KOLKATA;
import static com.binaydungdung.quickcommerce.storenetwork.TestStores.KORAMANGALA;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Request mapping, validation and the JSON shape. The admin role is checked by the server's security rules. */
@WebMvcTest(AdminStoreController.class)
@AutoConfigureMockMvc(addFilters = false)
class AdminStoreControllerTest {

    private static final UUID STORE_ID = UUID.fromString("8a0f6f43-4b8e-4f0e-9a52-3f1d0c6d2b11");
    private static final List<OpeningHours> HOURS = List.of(
            new OpeningHours(DayOfWeek.MONDAY, LocalTime.of(6, 0), LocalTime.of(2, 0)),
            new OpeningHours(DayOfWeek.SUNDAY, LocalTime.of(0, 0), LocalTime.of(0, 0)));
    private static final DarkStoreDetails STORE = new DarkStoreDetails(new StoreId(STORE_ID), "Koramangala 5th Block",
            "80 Feet Road, Koramangala, Bengaluru", KORAMANGALA, 3000, KOLKATA, StoreStatus.ACTIVE, HOURS,
            Instant.parse("2026-12-02T04:30:00Z"));

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private StoreNetworkService storeNetworkService;

    @Test
    void addingAStoreAnswers201WithItsLocationAndDetails() throws Exception {
        when(storeNetworkService.addDarkStore(any())).thenReturn(STORE);

        addStore(validBody())
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.LOCATION, "http://localhost/api/v1/admin/stores/" + STORE_ID))
                .andExpect(jsonPath("$.id").value(STORE_ID.toString()))
                .andExpect(jsonPath("$.name").value("Koramangala 5th Block"))
                .andExpect(jsonPath("$.latitude").value(12.9352))
                .andExpect(jsonPath("$.longitude").value(77.6245))
                .andExpect(jsonPath("$.serviceRadiusMeters").value(3000))
                .andExpect(jsonPath("$.timeZone").value("Asia/Kolkata"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.openingHours[0].day").value("MONDAY"))
                .andExpect(jsonPath("$.openingHours[0].opensAt").value("06:00"))
                .andExpect(jsonPath("$.openingHours[0].closesAt").value("02:00"))
                .andExpect(jsonPath("$.createdAt").value("2026-12-02T04:30:00Z"));

        verify(storeNetworkService).addDarkStore(new AddDarkStoreCommand("Koramangala 5th Block",
                "80 Feet Road, Koramangala, Bengaluru", KORAMANGALA, 3000, KOLKATA, HOURS));
    }

    @Test
    void missingOrOutOfRangeFieldsAre400() throws Exception {
        addStore(validBody().replace("\"name\": \"Koramangala 5th Block\"", "\"name\": \" \""))
                .andExpect(status().isBadRequest());
        addStore(validBody().replace("12.9352", "91")).andExpect(status().isBadRequest());
        addStore(validBody().replace("77.6245", "-181")).andExpect(status().isBadRequest());
        addStore(validBody().replace("3000", "99")).andExpect(status().isBadRequest());
        addStore(validBody().replace("3000", "15001")).andExpect(status().isBadRequest());
        addStore(validBody().replace("\"timeZone\": \"Asia/Kolkata\",", "")).andExpect(status().isBadRequest());

        verifyNoInteractions(storeNetworkService);
    }

    @Test
    void openingHoursMustNameEachDayAtMostOnceAndNotBeEmpty() throws Exception {
        addStore(validBody().replace("\"SUNDAY\"", "\"MONDAY\"")).andExpect(status().isBadRequest());
        addStore(validBody().replaceAll("(?s)\"openingHours\": \\[.*]", "\"openingHours\": []"))
                .andExpect(status().isBadRequest());
        addStore(validBody().replace("\"opensAt\": \"06:00\", ", "")).andExpect(status().isBadRequest());

        verifyNoInteractions(storeNetworkService);
    }

    @Test
    void anUnknownTimeZoneDayOrTimeIs400() throws Exception {
        addStore(validBody().replace("Asia/Kolkata", "Asia/Nowhere")).andExpect(status().isBadRequest());
        addStore(validBody().replace("\"SUNDAY\"", "\"FUNDAY\"")).andExpect(status().isBadRequest());
        addStore(validBody().replace("\"06:00\"", "\"25:00\"")).andExpect(status().isBadRequest());

        verifyNoInteractions(storeNetworkService);
    }

    @Test
    void aStoreIsReadById() throws Exception {
        when(storeNetworkService.findDarkStore(new StoreId(STORE_ID))).thenReturn(Optional.of(STORE));

        mockMvc.perform(get("/api/v1/admin/stores/{id}", STORE_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(STORE_ID.toString()))
                .andExpect(jsonPath("$.openingHours[1].day").value("SUNDAY"))
                .andExpect(jsonPath("$.openingHours[1].opensAt").value("00:00"));
    }

    @Test
    void anUnknownStoreIs404WithItsOwnCode() throws Exception {
        when(storeNetworkService.findDarkStore(any())).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/admin/stores/{id}", UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("STORE_NOT_FOUND"));
    }

    @Test
    void anIdThatIsNotAUuidIs400() throws Exception {
        mockMvc.perform(get("/api/v1/admin/stores/not-a-uuid")).andExpect(status().isBadRequest());

        verifyNoInteractions(storeNetworkService);
    }

    private ResultActions addStore(String body) throws Exception {
        return mockMvc.perform(post("/api/v1/admin/stores").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static String validBody() {
        return """
                {
                  "name": "Koramangala 5th Block",
                  "address": "80 Feet Road, Koramangala, Bengaluru",
                  "latitude": 12.9352,
                  "longitude": 77.6245,
                  "serviceRadiusMeters": 3000,
                  "timeZone": "Asia/Kolkata",
                  "openingHours": [
                    {"day": "MONDAY", "opensAt": "06:00", "closesAt": "02:00"},
                    {"day": "SUNDAY", "opensAt": "00:00", "closesAt": "00:00"}
                  ]
                }""";
    }
}