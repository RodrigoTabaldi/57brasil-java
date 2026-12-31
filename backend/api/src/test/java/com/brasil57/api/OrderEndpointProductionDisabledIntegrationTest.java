package com.brasil57.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "brasil57.environment=Production")
class OrderEndpointProductionDisabledIntegrationTest extends PostgresIntegrationTestBase {
    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;

    @Test
    void orderCreationIsDisabledOutsideTestingEnvironment() throws Exception {
        String email = "prod-order-" + UUID.randomUUID().toString().replace("-", "") + "@example.test";
        MvcResult reg = mockMvc.perform(post("/api/v1/account/register")
                        .header("Origin", "http://localhost")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fullName", "Cliente", "email", email, "phone", "11999999999",
                                "password", "StrongPassword1!", "confirmPassword", "StrongPassword1!"))))
                .andExpect(status().isOk()).andReturn();
        Cookie cookie = reg.getResponse().getCookie("BRASIL57_SESSION");

        mockMvc.perform(get("/api/v1/orders/preparation").cookie(cookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false));

        mockMvc.perform(post("/api/v1/orders")
                        .cookie(cookie)
                        .header("Origin", "http://localhost")
                        .header("Idempotency-Key", UUID.randomUUID().toString().replace("-", ""))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "address", Map.of("cep", "01001000", "street", "Rua A", "number", "10",
                                        "neighborhood", "Centro", "city", "São Paulo", "state", "SP"),
                                "shippingServiceId", "delivery"))))
                .andExpect(status().isNotFound());
    }
}
