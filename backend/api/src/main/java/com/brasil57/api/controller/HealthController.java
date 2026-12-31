package com.brasil57.api.controller;

import java.sql.Connection;
import java.util.Map;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class HealthController {
    private final DataSource primaryDataSource;
    private final Flyway flyway;

    public HealthController(@Qualifier("primaryDataSource") DataSource primaryDataSource, Flyway flyway) {
        this.primaryDataSource = primaryDataSource;
        this.flyway = flyway;
    }

    @GetMapping("/health/live")
    public ResponseEntity<String> live() {
        return ResponseEntity.ok("Healthy");
    }

    @GetMapping("/health/ready")
    public ResponseEntity<?> ready() {
        try (Connection conn = primaryDataSource.getConnection()) {
            if (!conn.isValid(2)) {
                return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
            }
            boolean hasPending = flyway.info().pending().length > 0;
            if (hasPending) {
                return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
            }
            return ResponseEntity.ok(Map.of("status", "ready"));
        } catch (Exception ex) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }
    }
}
