package com.brasil57.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "brasil57.environment=Development",
        "brasil57.internal-requests.token=internal-verification-token-32-characters"
})
class RequestValidationIntegrationTest extends PostgresIntegrationTestBase {
    private static final String TOKEN = "internal-verification-token-32-characters";

    @Autowired MockMvc mockMvc;

    @Test
    void internalRateLimitRequiresTheConfiguredSecret() throws Exception {
        for (int i = 0; i < 120; i++) {
            mockMvc.perform(get("/health/live")).andExpect(status().isOk());
        }
        mockMvc.perform(get("/health/live").header("X-Brasil57-Internal", "not-the-secret"))
                .andExpect(status().isTooManyRequests());
        mockMvc.perform(get("/health/live").header("X-Brasil57-Internal", TOKEN))
                .andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/api/v1/vehicles/models",
            "/api/v1/vehicles/versions",
            "/api/v1/vehicles/models?makeId=invalid",
            "/api/v1/vehicles/versions?modelId=invalid"
    })
    void invalidQueryParametersReturnBadRequest(String path) throws Exception {
        mockMvc.perform(get(path)).andExpect(status().isBadRequest());
    }
}
