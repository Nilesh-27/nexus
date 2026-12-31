package com.nexus.api.product.controller;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.http.MediaType.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ProductControllerTest extends com.nexus.api.security.SignedTokenTest {
    private static final String BASE = "/api/v1/products";
    private final String sku = "TEST-" + UUID.randomUUID();



    private String body(String code) {
        return """
                {"sku":"%s","name":"Scanner","unitPrice":12.99,"currency":"EUR"}
                """.formatted(code);
    }

    private String create() throws Exception {
        var response = performAs("ADMIN", post(BASE).contentType(APPLICATION_JSON).content(body(sku)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.sku").value(sku))
                .andExpect(jsonPath("$.active").value(true))
                .andReturn().getResponse();
        String location = response.getHeader("Location");
        assertNotNull(location);
        return location;
    }

    @Test
    void createsReadsUpdatesDeactivatesAndRestores() throws Exception {
        String location = create();
        performAs("ADMIN", get(location)).andExpect(status().isOk())
                .andExpect(jsonPath("$.sku").value(sku));
        performAs("ADMIN", put(location).contentType(APPLICATION_JSON).content("""
                {"name":"Reader","unitPrice":25,"currency":"USD"}
                """)).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Reader"))
                .andExpect(jsonPath("$.sku").value(sku));
        performAs("ADMIN", delete(location)).andExpect(status().isNoContent()).andExpect(content().string(""));
        performAs("ADMIN", get(location)).andExpect(jsonPath("$.active").value(false));
        performAs("ADMIN", post(location + "/activate")).andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true));
    }

    @Test
    void listsActiveAndInactiveProductsInPages() throws Exception {
        String location = create();
        performAs("ADMIN", get(BASE).param("size", "1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.page.size").value(1))
                .andExpect(jsonPath("$.page.number").value(0))
                .andExpect(jsonPath("$.content[0].active").value(true));
        performAs("ADMIN", delete(location)).andExpect(status().isNoContent());
        performAs("ADMIN", get(BASE).param("active", "false")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].active").value(false));
    }

    @Test
    void rejectsDuplicateSku() throws Exception {
        create();
        performAs("ADMIN", post(BASE).contentType(APPLICATION_JSON).content(body(sku.toLowerCase())))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    void returnsFieldErrors() throws Exception {
        performAs("ADMIN", post(BASE).contentType(APPLICATION_JSON).content("""
                {"sku":" ","unitPrice":-1,"currency":"eur"}
                """)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.sku").exists())
                .andExpect(jsonPath("$.errors.name").exists())
                .andExpect(jsonPath("$.errors.unitPrice").exists())
                .andExpect(jsonPath("$.errors.currency").exists());
    }

    @Test
    void handlesMissingResourcesAndMalformedRequests() throws Exception {
        performAs("ADMIN", get(BASE + "/" + UUID.randomUUID())).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
        performAs("ADMIN", get(BASE + "/bad-id")).andExpect(status().isBadRequest());
        performAs("ADMIN", post(BASE).contentType(APPLICATION_JSON).content("{"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.status").value(400));
        for (String query : new String[]{"page=-1", "size=0", "size=101", "active=unknown"}) {
            performAs("ADMIN", get(BASE + "?" + query)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.status").value(400));
        }
    }
}
