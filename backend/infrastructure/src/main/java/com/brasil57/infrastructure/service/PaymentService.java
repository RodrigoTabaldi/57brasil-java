package com.brasil57.infrastructure.service;

import com.brasil57.application.PaymentGateway;
import com.brasil57.application.PaymentProvider;
import com.brasil57.domain.Order;
import com.brasil57.domain.OrderStatus;
import com.brasil57.domain.Payment;
import com.brasil57.domain.PaymentStatus;
import com.brasil57.infrastructure.repository.OrderRepository;
import com.brasil57.infrastructure.repository.PaymentEventRepository;
import com.brasil57.infrastructure.repository.PaymentRepository;
import com.brasil57.infrastructure.service.OrderReservationService.ConfirmPaymentOutcome;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

public class PaymentService {
    private final PaymentRepository paymentRepository;
    private final PaymentEventRepository paymentEventRepository;
    private final OrderRepository orderRepository;
    private final OrderReservationService orderReservationService;
    private final JdbcTemplate jdbcTemplate;
    private final PaymentGateway gateway;

    public PaymentService(
            PaymentRepository paymentRepository,
            PaymentEventRepository paymentEventRepository,
            OrderRepository orderRepository,
            OrderReservationService orderReservationService,
            JdbcTemplate jdbcTemplate,
            PaymentGateway gateway) {
        this.paymentRepository = paymentRepository;
        this.paymentEventRepository = paymentEventRepository;
        this.orderRepository = orderRepository;
        this.orderReservationService = orderReservationService;
        this.jdbcTemplate = jdbcTemplate;
        this.gateway = gateway;
    }

    public Payment createPayment(UUID orderId, PaymentGateway.PaymentMethod method, String idempotencyKey) {
        if (orderId == null || orderId.equals(new UUID(0, 0)) || idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 100) {
            throw new IllegalArgumentException("Dados de pagamento inválidos.");
        }
        if (!gateway.availableMethods().contains(method)) {
            throw new UnsupportedOperationException("Forma de pagamento indisponível.");
        }
        Optional<Payment> existing = paymentRepository.findByProviderAndIdempotencyKey(gateway.provider(), idempotencyKey);
        if (existing.isPresent()) {
            Payment p = existing.get();
            if (!p.getOrderId().equals(orderId) || !p.getPaymentMethod().equals(method.name())) {
                throw new IllegalStateException("Chave de idempotência usada para outro pagamento.");
            }
            return p;
        }
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new IllegalStateException("Pedido inexistente."));
        if (order.getStatus() != OrderStatus.AwaitingPayment) {
            throw new IllegalStateException("Pedido não aguarda pagamento.");
        }
        BigDecimal amount = order.getItemsTotal().add(order.getShippingTotal());
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalStateException("Total do pedido inválido.");
        }
        if (paymentRepository.existsByOrderIdAndStatusIn(orderId, List.of(PaymentStatus.Pending, PaymentStatus.Paid))) {
            throw new IllegalStateException("Já existe pagamento ativo para este pedido.");
        }

        Payment payment = new Payment();
        payment.setOrderId(orderId);
        payment.setProvider(gateway.provider());
        payment.setPaymentMethod(method.name());
        payment.setAmount(amount);
        payment.setIdempotencyKey(idempotencyKey);
        paymentRepository.saveAndFlush(payment);

        PaymentGateway.ChargeResult charge = gateway.createCharge(
                new PaymentGateway.CreateChargeRequest(orderId, amount, payment.getCurrency(), method, idempotencyKey)
        );
        payment.setProviderPaymentId(charge.providerPaymentId());
        payment.setExpiresAt(charge.expiresAt());
        payment.setUpdatedAt(OffsetDateTime.now(ZoneOffset.UTC));
        return paymentRepository.saveAndFlush(payment);
    }

    public Optional<Payment> getPaymentStatus(UUID paymentId) {
        return paymentRepository.findById(paymentId);
    }

    public void cancelPayment(UUID paymentId, String idempotencyKey) {
        Payment payment = loadCharge(paymentId);
        if (payment.getStatus() != PaymentStatus.Pending) {
            throw new IllegalStateException("Pagamento não pode ser cancelado.");
        }
        gateway.cancel(payment.getProviderPaymentId(), idempotencyKey);
        refreshStatus(payment);
    }

    public void refundPayment(UUID paymentId, String idempotencyKey) {
        Payment payment = loadCharge(paymentId);
        if (payment.getStatus() != PaymentStatus.Paid) {
            throw new IllegalStateException("Pagamento não pode ser reembolsado.");
        }
        gateway.refund(payment.getProviderPaymentId(), payment.getAmount(), idempotencyKey);
        refreshStatus(payment);
    }

    public boolean processWebhook(byte[] payload, Map<String, String> headers) {
        if (!gateway.verifyWebhook(payload, headers)) return false;
        PaymentGateway.GatewayWebhookEvent notification = gateway.parseWebhook(payload);
        if (notification.eventId() == null || notification.eventId().isBlank()
                || notification.providerPaymentId() == null || notification.providerPaymentId().isBlank()) {
            return false;
        }
        Payment payment = paymentRepository.findByProviderAndProviderPaymentId(gateway.provider(), notification.providerPaymentId())
                .orElse(null);
        if (payment == null) return false;
        UUID eventId = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        int inserted = jdbcTemplate.update("""
                INSERT INTO "PaymentEvents" ("Id", "Provider", "ProviderEventId", "ProviderPaymentId", "ReceivedAt")
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT ("Provider", "ProviderEventId") DO NOTHING
                """, eventId, gateway.provider(), notification.eventId(), notification.providerPaymentId(), now);
        if (inserted == 0 && paymentEventRepository.existsByProviderAndProviderEventIdAndProcessedAtIsNotNull(
                gateway.provider(), notification.eventId())) {
            return true;
        }
        refreshStatus(payment);
        jdbcTemplate.update("""
                UPDATE "PaymentEvents" SET "ProcessedAt" = ? WHERE "Id" = ?
                """, OffsetDateTime.now(ZoneOffset.UTC), eventId);
        return true;
    }

    private Payment loadCharge(UUID paymentId) {
        Payment payment = paymentRepository.findByIdAndProvider(paymentId, gateway.provider())
                .orElseThrow(() -> new IllegalStateException("Pagamento inexistente."));
        if (payment.getProviderPaymentId() == null || payment.getProviderPaymentId().isBlank()) {
            throw new IllegalStateException("Cobrança ainda não vinculada.");
        }
        return payment;
    }

    private void refreshStatus(Payment payment) {
        PaymentGateway.ChargeResult charge = gateway.getCharge(payment.getProviderPaymentId());
        if (!payment.getProviderPaymentId().equals(charge.providerPaymentId())) {
            throw new IllegalStateException("Identificador de cobrança divergente.");
        }
        if (charge.status() == PaymentGateway.GatewayPaymentStatus.Paid) {
            ConfirmPaymentOutcome result = orderReservationService.confirmPayment(
                    new PaymentProvider.PaymentResult(
                            charge.providerPaymentId(),
                            payment.getOrderId().toString(),
                            payment.getAmount(),
                            payment.getCurrency(),
                            "approved"
                    )
            );
            if (result != ConfirmPaymentOutcome.Confirmed && result != ConfirmPaymentOutcome.Replayed) {
                throw new IllegalStateException("Confirmação do pedido recusada: " + result + ".");
            }
        }
        payment.setStatus(switch (charge.status()) {
            case Paid -> PaymentStatus.Paid;
            case Failed -> PaymentStatus.Failed;
            case Cancelled -> PaymentStatus.Cancelled;
            case Refunded -> PaymentStatus.Refunded;
            default -> PaymentStatus.Pending;
        });
        if (payment.getStatus() == PaymentStatus.Paid && payment.getPaidAt() == null) {
            payment.setPaidAt(OffsetDateTime.now(ZoneOffset.UTC));
        }
        payment.setUpdatedAt(OffsetDateTime.now(ZoneOffset.UTC));
        paymentRepository.saveAndFlush(payment);
    }
}
