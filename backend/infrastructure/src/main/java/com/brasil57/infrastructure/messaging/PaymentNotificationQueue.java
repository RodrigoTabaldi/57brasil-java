package com.brasil57.infrastructure.messaging;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.ConnectionFactory;
import com.rabbitmq.client.GetResponse;
import com.rabbitmq.client.MessageProperties;
import java.io.Closeable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;

/**
 * The PostgreSQL inbox is authoritative. This queue only reduces processing latency.
 */
public class PaymentNotificationQueue implements Closeable {
    public static final String QUEUE_NAME = "payment-notifications";

    private final String host;
    private final String password;
    private final int port;
    private final ReentrantLock connectLock = new ReentrantLock();
    private volatile Connection connection;

    public PaymentNotificationQueue(String host, String password) {
        this(host, password, 5672);
    }

    public PaymentNotificationQueue(String host, String password, int port) {
        this.host = host;
        this.password = password;
        this.port = port;
    }

    public boolean isEnabled() {
        return host != null && !host.isBlank();
    }

    private Connection getConnection() throws IOException, TimeoutException {
        Connection current = this.connection;
        if (current != null && current.isOpen()) {
            return current;
        }
        connectLock.lock();
        try {
            if (this.connection != null && this.connection.isOpen()) {
                return this.connection;
            }
            if (this.connection != null) {
                try { this.connection.close(); } catch (Exception ignored) {}
            }
            ConnectionFactory factory = new ConnectionFactory();
            factory.setHost(host);
            factory.setPort(port);
            factory.setUsername("brasil57");
            factory.setPassword(password != null ? password : "");
            factory.setConnectionTimeout(2000);
            this.connection = factory.newConnection();
            return this.connection;
        } finally {
            connectLock.unlock();
        }
    }

    public void publish(UUID notificationId) throws IOException, TimeoutException, InterruptedException {
        if (!isEnabled()) return;
        Connection conn = getConnection();
        try (Channel channel = conn.createChannel()) {
            channel.confirmSelect();
            channel.queueDeclare(QUEUE_NAME, true, false, false, null);
            AMQP.BasicProperties props = MessageProperties.PERSISTENT_TEXT_PLAIN;
            channel.basicPublish("", QUEUE_NAME, true, props, notificationId.toString().getBytes(StandardCharsets.US_ASCII));
            channel.waitForConfirmsOrDie(5000);
        }
    }

    public boolean processNext(Consumer<UUID> processor) throws IOException, TimeoutException {
        if (!isEnabled()) return false;
        Connection conn = getConnection();
        try (Channel channel = conn.createChannel()) {
            channel.queueDeclare(QUEUE_NAME, true, false, false, null);
            GetResponse delivery = channel.basicGet(QUEUE_NAME, false);
            if (delivery == null) return false;
            try {
                String body = new String(delivery.getBody(), StandardCharsets.US_ASCII);
                try {
                    UUID id = UUID.fromString(body);
                    processor.accept(id);
                } catch (IllegalArgumentException ignored) {
                    // Malformed message is acked to avoid poison loops
                }
                channel.basicAck(delivery.getEnvelope().getDeliveryTag(), false);
                return true;
            } catch (Exception ex) {
                channel.basicNack(delivery.getEnvelope().getDeliveryTag(), false, true);
                throw ex;
            }
        }
    }

    @Override
    public void close() {
        connectLock.lock();
        try {
            if (this.connection != null) {
                try { this.connection.close(); } catch (Exception ignored) {}
                this.connection = null;
            }
        } finally {
            connectLock.unlock();
        }
    }
}
