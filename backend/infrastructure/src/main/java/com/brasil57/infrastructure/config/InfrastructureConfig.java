package com.brasil57.infrastructure.config;

import com.brasil57.application.PaymentGateway;
import com.brasil57.application.PaymentProvider;
import com.brasil57.application.ShippingProvider;
import com.brasil57.infrastructure.messaging.PaymentNotificationQueue;
import com.brasil57.infrastructure.providers.AbacatePayPaymentGateway;
import com.brasil57.infrastructure.providers.MelhorEnvioShippingProvider;
import com.brasil57.infrastructure.providers.MercadoPagoPaymentProvider;
import com.brasil57.infrastructure.providers.StripePaymentGateway;
import com.brasil57.infrastructure.repository.OrderRepository;
import com.brasil57.infrastructure.repository.PaymentEventRepository;
import com.brasil57.infrastructure.repository.PaymentRepository;
import com.brasil57.infrastructure.security.AspNetIdentityPasswordEncoder;
import com.brasil57.infrastructure.service.OrderReservationService;
import com.brasil57.infrastructure.service.PaymentService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.client.RestClient;

@Configuration
public class InfrastructureConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new AspNetIdentityPasswordEncoder();
    }

    @Bean
    public PaymentNotificationQueue paymentNotificationQueue(
            @Value("${brasil57.rabbitmq.host:}") String host,
            @Value("${brasil57.rabbitmq.password:}") String password,
            @Value("${brasil57.rabbitmq.port:5672}") int port) {
        return new PaymentNotificationQueue(host, password, port);
    }

    @Bean
    @Nullable
    public ShippingProvider shippingProvider(
            ObjectMapper objectMapper,
            @Value("${brasil57.shipping.token:}") String token,
            @Value("${brasil57.shipping.origin-cep:}") String originCep,
            @Value("${brasil57.shipping.user-agent:}") String userAgent,
            @Value("${brasil57.shipping.environment:}") String environment) {
        if (token == null || token.isBlank()
                || originCep == null || originCep.length() != 8 || !originCep.chars().allMatch(Character::isDigit)
                || userAgent == null || userAgent.isBlank()
                || !("sandbox".equals(environment) || "production".equals(environment))) {
            return null;
        }
        RestClient client = buildTimeoutRestClient(Duration.ofSeconds(10));
        return new MelhorEnvioShippingProvider(client, objectMapper, token, originCep, userAgent, "sandbox".equals(environment));
    }

    @Bean
    @Nullable
    public PaymentProvider paymentProvider(
            ObjectMapper objectMapper,
            @Value("${brasil57.payment.enable-webhook:false}") boolean webhookEnabled,
            @Value("${brasil57.payment.access-token:}") String accessToken,
            @Value("${brasil57.payment.webhook-secret:}") String webhookSecret,
            @Value("${brasil57.payment.site-url:}") String siteUrlText) {
        if (!webhookEnabled) {
            return null;
        }
        if (accessToken == null || accessToken.isBlank()
                || webhookSecret == null || webhookSecret.isBlank()
                || siteUrlText == null || siteUrlText.isBlank()) {
            throw new IllegalStateException("Configuração de webhook de pagamento incompleta.");
        }
        URI siteUrl;
        try {
            siteUrl = URI.create(siteUrlText);
        } catch (Exception ex) {
            throw new IllegalStateException("Configuração de webhook de pagamento incompleta.", ex);
        }
        if (!"https".equalsIgnoreCase(siteUrl.getScheme())) {
            throw new IllegalStateException("Configuração de webhook de pagamento incompleta.");
        }
        RestClient client = buildTimeoutRestClient(Duration.ofSeconds(10));
        return new MercadoPagoPaymentProvider(client, objectMapper, accessToken, webhookSecret, siteUrl);
    }

    @Bean
    @ConditionalOnExpression("!'${brasil57.payment.gateway:}'.isBlank()")
    public PaymentGateway paymentGateway(@Value("${brasil57.payment.gateway:}") String gateway) {
        return switch (gateway.toLowerCase()) {
            case "stripe" -> new StripePaymentGateway();
            case "abacatepay" -> new AbacatePayPaymentGateway();
            default -> throw new IllegalStateException("Gateway de pagamento desconhecido.");
        };
    }

    @Bean
    @ConditionalOnExpression("!'${brasil57.payment.gateway:}'.isBlank()")
    public PaymentService paymentService(
            PaymentRepository paymentRepository,
            PaymentEventRepository paymentEventRepository,
            OrderRepository orderRepository,
            OrderReservationService orderReservationService,
            JdbcTemplate jdbcTemplate,
            PaymentGateway paymentGateway) {
        return new PaymentService(paymentRepository, paymentEventRepository, orderRepository, orderReservationService, jdbcTemplate, paymentGateway);
    }

    private static RestClient buildTimeoutRestClient(Duration timeout) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(timeout)
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(timeout);
        return RestClient.builder().requestFactory(factory).build();
    }
}
