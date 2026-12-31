package com.brasil57.api.controller;

import com.brasil57.application.PaymentProvider;
import com.brasil57.infrastructure.messaging.PaymentNotificationQueue;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/payments/mercado-pago")
@ConditionalOnProperty(name = "brasil57.payment.enable-webhook", havingValue = "true")
public class PaymentWebhookController {
    private static final Logger log = LoggerFactory.getLogger(PaymentWebhookController.class);

    private final PaymentProvider paymentProvider;
    private final PaymentNotificationQueue queue;
    private final JdbcTemplate jdbcTemplate;

    public PaymentWebhookController(
            PaymentProvider paymentProvider,
            PaymentNotificationQueue queue,
            JdbcTemplate jdbcTemplate) {
        this.paymentProvider = paymentProvider;
        this.queue = queue;
        this.jdbcTemplate = jdbcTemplate;
    }

    @PostMapping("/webhooks")
    public ResponseEntity<Void> receive(
            @RequestParam(name = "type", required = false) String type,
            @RequestParam(name = "data.id", required = false) String paymentId,
            @RequestHeader(name = "x-request-id", required = false) String requestId,
            @RequestHeader(name = "x-signature", required = false) String signature) {
        if (!"payment".equals(type)) {
            return ResponseEntity.ok().build();
        }
        if (requestId == null || requestId.isEmpty() || requestId.length() > 100
                || paymentId == null || paymentId.isEmpty() || paymentId.length() > 30
                || !paymentId.chars().allMatch(Character::isDigit)
                || !paymentProvider.verifyWebhook(signature != null ? signature : "", requestId, paymentId)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        UUID notificationId = UUID.randomUUID();
        int inserted = jdbcTemplate.update("""
                INSERT INTO "PaymentNotifications" ("Id", "RequestId", "PaymentId", "ReceivedAt", "NextAttemptAt", "Attempts")
                VALUES (?, ?, ?, ?, ?, 0)
                ON CONFLICT ("RequestId") DO NOTHING
                """, notificationId, requestId, paymentId, now, now);
        if (inserted == 1) {
            try {
                queue.publish(notificationId);
            } catch (Exception ex) {
                log.warn("Fila de pagamentos indisponível; inbox será processada pelo polling: {}", ex.getMessage());
            }
        }
        return ResponseEntity.accepted().build();
    }
}
