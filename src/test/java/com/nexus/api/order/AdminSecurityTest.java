package com.nexus.api.order;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class AdminSecurityTest {
    @Test
    void adminQueueIsLockedByDefault(@Autowired MockMvc mvc) throws Exception {
        mvc.perform(get("/api/v1/admin/dead-letters")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/admin/dead-letters").header("Authorization", "Bearer untrusted"))
                .andExpect(status().isUnauthorized());
    }
}
