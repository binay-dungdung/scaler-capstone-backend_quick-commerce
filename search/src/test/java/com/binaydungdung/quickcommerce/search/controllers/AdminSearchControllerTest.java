package com.binaydungdung.quickcommerce.search.controllers;

import com.binaydungdung.quickcommerce.search.api.RebuildStart;
import com.binaydungdung.quickcommerce.search.api.SearchIndexService;
import com.binaydungdung.quickcommerce.search.api.SearchIndexStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AdminSearchController.class)
@AutoConfigureMockMvc(addFilters = false)
class AdminSearchControllerTest {

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private SearchIndexService indexService;

    @Test
    void getIndexShouldReturnStatus() throws Exception {
        when(indexService.status()).thenReturn(new SearchIndexStatus(true, true, "products-v1", "products", false));

        mockMvc.perform(get("/api/v1/admin/search/index"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.ready").value(true))
                .andExpect(jsonPath("$.index").value("products-v1"))
                .andExpect(jsonPath("$.alias").value("products"))
                .andExpect(jsonPath("$.rebuilding").value(false));
    }

    @Test
    void rebuildWhenStartedShouldReturn202() throws Exception {
        when(indexService.startRebuild()).thenReturn(RebuildStart.STARTED);
        when(indexService.status()).thenReturn(new SearchIndexStatus(true, false, "products-v1", "products", true));

        mockMvc.perform(post("/api/v1/admin/search/index/rebuild"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.rebuilding").value(true));
    }

    @Test
    void rebuildWhenRunningShouldReturn409() throws Exception {
        when(indexService.startRebuild()).thenReturn(RebuildStart.ALREADY_RUNNING);

        mockMvc.perform(post("/api/v1/admin/search/index/rebuild"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("REBUILD_RUNNING"));
    }

    @Test
    void rebuildWhenIndexIsOffShouldReturn409() throws Exception {
        when(indexService.startRebuild()).thenReturn(RebuildStart.INDEX_OFF);

        mockMvc.perform(post("/api/v1/admin/search/index/rebuild"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SEARCH_INDEX_OFF"));
    }
}
