package com.brasil57.worker;

import com.brasil57.application.PaymentProvider;
import com.brasil57.infrastructure.messaging.PaymentNotificationQueue;
import com.brasil57.infrastructure.service.OrderReservationService;
import com.brasil57.infrastructure.service.OrderReservationService.ConfirmPaymentOutcome;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "brasil57.payment.enable-webhook", havingValue = "true")
public class PaymentNotificationWorker {
    private static final Logger log = LoggerFactory.getLogger(PaymentNotificationWorker.class);
    private static final int MAX_ATTEMPTS = 20;

    private record DueNotification(UUID id, String paymentId, int attempts) {}

    private final JdbcTemplate jdbcTemplate;
    private final PaymentProvider paymentProvider;
    private final OrderReservationService orderReservationService;
    private final PaymentNotificationQueue queue;

    public PaymentNotificationWorker(
            JdbcTemplate jdbcTemplate,
            PaymentProvider paymentProvider,
            OrderReservationService orderReservationService,
            PaymentNotificationQueue queue) {
        this.jdbcTemplate = jdbcTemplate;
        this.paymentProvider = paymentProvider;
        this.orderReservationService = orderReservationService;
        this.queue = queue;
    }

    @Scheduled(fixedDelay = 2000)
    public void tick() {
        boolean handledFromQueue = false;
        try {
            if (queue.isEnabled()) {
                handledFromQueue = queue.processNext(id -> processBatch(id));
            }
        } catch (Exception ex) {
            log.warn("Fila indisponível; processando inbox pelo PostgreSQL: {}", ex.getMessage());
        }
        if (!handledFromQueue) {
            try {
                processBatch(null);
            } catch (Exception ex) {
                log.error("Falha ao consultar notificações de pagamento.", ex);
            }
        }
    }

    public void processBatch(UUID notificationId) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        List<DueNotification> due;
        if (notificationId == null) {
            due = jdbcTemplate.query("""
                    SELECT "Id", "PaymentId", "Attempts"
                    FROM "PaymentNotifications"
                    WHERE "ProcessedAt" IS NULL
                      AND "NextAttemptAt" <= ?
                      AND ("LeaseUntil" IS NULL OR "LeaseUntil" < ?)
                    ORDER BY "ReceivedAt" ASC
                    LIMIT 10
                    """, (rs, rn) -> new DueNotification(
                    rs.getObject("Id", UUID.class),
                    rs.getString("PaymentId"),
                    rs.getInt("Attempts")
            ), now, now);
        } else {
            due = jdbcTemplate.query("""
                    SELECT "Id", "PaymentId", "Attempts"
                    FROM "PaymentNotifications"
                    WHERE "ProcessedAt" IS NULL
                      AND "NextAttemptAt" <= ?
                      AND ("LeaseUntil" IS NULL OR "LeaseUntil" < ?)
                      AND "Id" = ?
                    ORDER BY "ReceivedAt" ASC
                    LIMIT 10
                    """, (rs, rn) -> new DueNotification(
                    rs.getObject("Id", UUID.class),
                    rs.getString("PaymentId"),
                    rs.getInt("Attempts")
            ), now, now, notificationId);
        }

        for (DueNotification notification : due) {
            OffsetDateTime claimTime = OffsetDateTime.now(ZoneOffset.UTC);
            int claimed = jdbcTemplate.update("""
                    UPDATE "PaymentNotifications"
                    SET "LeaseUntil" = ?
                    WHERE "Id" = ? AND "ProcessedAt" IS NULL AND ("LeaseUntil" IS NULL OR "LeaseUntil" < ?)
                    """, claimTime.plusMinutes(1), notification.id(), claimTime);
            if (claimed != 1) continue;

            try {
                PaymentProvider.PaymentResult payment = paymentProvider.getPayment(notification.paymentId());
                ConfirmPaymentOutcome outcome = orderReservationService.confirmPayment(payment);
                if (outcome == ConfirmPaymentOutcome.NotApproved) {
                    scheduleRetry(notification.id(), notification.attempts(), outcome.name());
                    continue;
                }
                jdbcTemplate.update("""
                        UPDATE "PaymentNotifications"
                        SET "ProcessedAt" = ?, "LeaseUntil" = NULL, "Outcome" = ?, "Attempts" = "Attempts" + 1
                        WHERE "Id" = ?
                        """, OffsetDateTime.now(ZoneOffset.UTC), outcome.name(), notification.id());
                if (outcome == ConfirmPaymentOutcome.Mismatch || outcome == ConfirmPaymentOutcome.ConflictingPayment) {
                    log.error("Pagamento {} exige revisão: {}", notification.paymentId(), outcome);
                }
            } catch (Exception ex) {
                scheduleRetry(notification.id(), notification.attempts(), "ProviderError");
                log.warn("Falha ao processar pagamento {}; nova tentativa agendada: {}", notification.paymentId(), ex.getMessage());
            }
        }
    }

    private void scheduleRetry(UUID id, int attempts, String outcome) {
        int nextAttemptCount = attempts + 1;
        if (nextAttemptCount >= MAX_ATTEMPTS) {
            jdbcTemplate.update("""
                    UPDATE "PaymentNotifications"
                    SET "ProcessedAt" = ?, "LeaseUntil" = NULL, "Outcome" = ?, "Attempts" = ?
                    WHERE "Id" = ? AND "ProcessedAt" IS NULL
                    """, OffsetDateTime.now(ZoneOffset.UTC), outcome + ":MaxAttemptsExceeded", nextAttemptCount, id);
            return;
        }
        long delaySeconds = Math.min(300L, 1L << Math.min(nextAttemptCount, 8));
        jdbcTemplate.update("""
                UPDATE "PaymentNotifications"
                SET "LeaseUntil" = NULL, "NextAttemptAt" = ?, "Outcome" = ?, "Attempts" = ?
                WHERE "Id" = ? AND "ProcessedAt" IS NULL
                """, OffsetDateTime.now(ZoneOffset.UTC).plusSeconds(delaySeconds), outcome, nextAttemptCount, id);
    }
}
