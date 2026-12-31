package com.brasil57.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.brasil57.api.seed.PartTypeSeed;
import com.brasil57.domain.PartType;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "brasil57.environment=Development")
class PartTypeCatalogIntegrationTest extends PostgresIntegrationTestBase {
    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired PartTypeSeed partTypeSeed;
    @Autowired JdbcTemplate jdbcTemplate;

    @Test
    void seedIsUniqueSearchableAndPreservesAdminEdits() throws Exception {
        partTypeSeed.ensure();
        List<PartType> initial = PartTypeSeed.initialTypes();
        assertEquals(100, initial.size());
        assertEquals(100, initial.stream().map(PartType::getId).distinct().count());
        assertEquals(100, initial.stream().map(PartType::getSlug).distinct().count());
        assertEquals(10, initial.stream().map(PartType::getGroupSlug).distinct().count());
        assertTrue(initial.stream().allMatch(x -> PartTypeSeed.AWAITING_SUPPLIER.equals(x.getStatus())));

        UUID firstId = initial.get(0).getId();
        jdbcTemplate.update("UPDATE \"PartTypes\" SET \"Name\" = ? WHERE \"Id\" = ?", "Nome editado pelo administrador", firstId);
        partTypeSeed.ensure();
        String persisted = jdbcTemplate.queryForObject("SELECT \"Name\" FROM \"PartTypes\" WHERE \"Id\" = ?", String.class, firstId);
        assertEquals("Nome editado pelo administrador", persisted);

        JsonNode firstPage = getJson("/api/v1/part-types");
        assertTrue(firstPage.get("total").asInt() >= 100);
        assertEquals(24, firstPage.get("items").size());

        List<String> allIds = new ArrayList<>();
        for (int p = 1; p <= 5; p++) {
            JsonNode pageNode = getJson("/api/v1/part-types?page=" + p);
            for (JsonNode item : pageNode.get("items")) {
                allIds.add(item.get("id").asText());
            }
        }
        assertEquals(100, allIds.size());
        assertEquals(100, new HashSet<>(allIds).size());

        JsonNode searchAccent = getJson("/api/v1/part-types?q=homocinética");
        JsonNode searchPlain = getJson("/api/v1/part-types?q=homocinetica");
        assertEquals(2, searchAccent.get("total").asInt());
        assertEquals(2, searchPlain.get("total").asInt());

        JsonNode group = getJson("/api/v1/part-types?group=filtros");
        assertEquals(10, group.get("total").asInt());

        JsonNode detail = getJson("/api/v1/part-types/filtro-de-oleo");
        assertEquals("Nome editado pelo administrador", detail.get("name").asText());
        assertNotNull(detail.get("imageUrl").asText());

        Set<String> fieldNames = new HashSet<>();
        detail.fieldNames().forEachRemaining(fieldNames::add);
        assertFalse(fieldNames.contains("sku"));
        assertFalse(fieldNames.contains("price"));
        assertFalse(fieldNames.contains("available"));
        assertFalse(fieldNames.contains("vehicleFamilies"));
        assertFalse(fieldNames.contains("status"));
    }

    private JsonNode getJson(String url) throws Exception {
        String body = mockMvc.perform(get(url)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body);
    }
}
