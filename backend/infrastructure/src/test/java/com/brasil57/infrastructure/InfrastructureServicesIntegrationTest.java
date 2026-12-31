package com.brasil57.infrastructure;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.brasil57.infrastructure.messaging.PaymentNotificationQueue;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisPassword;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

@Testcontainers(disabledWithoutDocker = true)
class InfrastructureServicesIntegrationTest {
    @Container
    static final RabbitMQContainer RABBITMQ = new RabbitMQContainer(DockerImageName.parse("rabbitmq:4-management-alpine"))
            .withAdminUser("brasil57")
            .withAdminPassword("test-rabbit-pass");

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withCommand("redis-server", "--requirepass", "test-redis-pass")
            .withExposedPorts(6379);

    @Test
    void rabbitMqDeliversPersistedNotificationId() throws Exception {
        try (PaymentNotificationQueue queue = new PaymentNotificationQueue(
                RABBITMQ.getHost(), "test-rabbit-pass", RABBITMQ.getAmqpPort())) {
            UUID id = UUID.randomUUID();
            queue.publish(id);
            AtomicReference<UUID> received = new AtomicReference<>();
            for (int i = 0; i < 5 && received.get() == null; i++) {
                queue.processNext(received::set);
            }
            assertEquals(id, received.get());
        }
    }

    @Test
    void rabbitMqReusesPooledChannelsAcrossConcurrentPublishes() throws Exception {
        try (PaymentNotificationQueue queue = new PaymentNotificationQueue(
                RABBITMQ.getHost(), "test-rabbit-pass", RABBITMQ.getAmqpPort());
             ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            int count = 20;
            Set<UUID> sent = new HashSet<>();
            List<CompletableFuture<Void>> futures = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                UUID id = UUID.randomUUID();
                sent.add(id);
                futures.add(CompletableFuture.runAsync(() -> {
                    try {
                        queue.publish(id);
                    } catch (Exception ex) {
                        throw new RuntimeException(ex);
                    }
                }, pool));
            }
            CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();

            Set<UUID> received = new HashSet<>();
            for (int i = 0; i < 40 && received.size() < count; i++) {
                queue.processNext(received::add);
            }
            assertEquals(sent, received);
        }
    }

    @Test
    void redisStoresAndRetrievesSharedValue() {
        RedisStandaloneConfiguration cfg = new RedisStandaloneConfiguration(REDIS.getHost(), REDIS.getMappedPort(6379));
        cfg.setPassword(RedisPassword.of("test-redis-pass"));
        LettuceConnectionFactory factory = new LettuceConnectionFactory(cfg);
        factory.afterPropertiesSet();
        try {
            StringRedisTemplate redis = new StringRedisTemplate(factory);
            String key = "integration:" + UUID.randomUUID();
            redis.opsForValue().set(key, "ok", Duration.ofSeconds(10));
            assertEquals("ok", redis.opsForValue().get(key));
            redis.delete(key);
        } finally {
            factory.destroy();
        }
    }
}
