package com.brasil57.infrastructure.messaging;

import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.ConnectionFactory;
import com.rabbitmq.client.GetResponse;
import com.rabbitmq.client.MessageProperties;
import java.io.Closeable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;

/**
 * The PostgreSQL inbox is authoritative. This queue only reduces processing latency.
 */
public class PaymentNotificationQueue implements Closeable {
    public static final String QUEUE_NAME = "payment-notifications";
    private static final int MAX_POOLED_CHANNELS = 32;

    private final String host;
    private final String password;
    private final int port;
    private final ReentrantLock connectLock = new ReentrantLock();
    private final ChannelPool publishChannels = new ChannelPool(true);
    private final ChannelPool consumeChannels = new ChannelPool(false);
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
            publishChannels.clear();
            consumeChannels.clear();
            closeQuietly(this.connection);
            this.connection = null;

            ConnectionFactory factory = new ConnectionFactory();
            factory.setHost(host);
            factory.setPort(port);
            factory.setUsername("brasil57");
            factory.setPassword(password != null ? password : "");
            factory.setConnectionTimeout(2000);
            factory.setAutomaticRecoveryEnabled(true);
            factory.setTopologyRecoveryEnabled(true);

            Connection newConnection = factory.newConnection();
            try (Channel setupChannel = newConnection.createChannel()) {
                setupChannel.queueDeclare(QUEUE_NAME, true, false, false, null);
            } catch (IOException | TimeoutException ex) {
                closeQuietly(newConnection);
                throw ex;
            }
            this.connection = newConnection;
            return newConnection;
        } finally {
            connectLock.unlock();
        }
    }

    public void publish(UUID notificationId) throws IOException, TimeoutException, InterruptedException {
        if (!isEnabled()) return;
        Connection conn = getConnection();
        Channel channel = publishChannels.borrow(conn);
        boolean healthy = false;
        try {
            channel.basicPublish("", QUEUE_NAME, true, MessageProperties.PERSISTENT_TEXT_PLAIN,
                    notificationId.toString().getBytes(StandardCharsets.US_ASCII));
            channel.waitForConfirmsOrDie(5000);
            healthy = true;
        } finally {
            if (healthy) {
                publishChannels.release(channel, this.connection);
            } else {
                closeQuietly(channel);
            }
        }
    }

    public boolean processNext(Consumer<UUID> processor) throws IOException, TimeoutException {
        if (!isEnabled()) return false;
        Connection conn = getConnection();
        Channel channel = consumeChannels.borrow(conn);
        boolean healthy = false;
        try {
            GetResponse delivery = channel.basicGet(QUEUE_NAME, false);
            if (delivery == null) {
                healthy = true;
                return false;
            }
            try {
                String body = new String(delivery.getBody(), StandardCharsets.US_ASCII);
                try {
                    UUID id = UUID.fromString(body);
                    processor.accept(id);
                } catch (IllegalArgumentException ignored) {
                    // Malformed message is acked to avoid poison loops
                }
                channel.basicAck(delivery.getEnvelope().getDeliveryTag(), false);
                healthy = true;
                return true;
            } catch (Exception ex) {
                channel.basicNack(delivery.getEnvelope().getDeliveryTag(), false, true);
                healthy = true;
                throw ex;
            }
        } finally {
            if (healthy) {
                consumeChannels.release(channel, this.connection);
            } else {
                closeQuietly(channel);
            }
        }
    }

    @Override
    public void close() {
        connectLock.lock();
        try {
            publishChannels.clear();
            consumeChannels.clear();
            closeQuietly(this.connection);
            this.connection = null;
        } finally {
            connectLock.unlock();
        }
    }

    private static void closeQuietly(Channel channel) {
        if (channel != null) {
            try {
                channel.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static void closeQuietly(Connection conn) {
        if (conn != null) {
            try {
                conn.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static final class ChannelPool {
        private final boolean publisherConfirms;
        private final ConcurrentLinkedDeque<Channel> pool = new ConcurrentLinkedDeque<>();
        private final AtomicInteger size = new AtomicInteger();

        private ChannelPool(boolean publisherConfirms) {
            this.publisherConfirms = publisherConfirms;
        }

        Channel borrow(Connection conn) throws IOException {
            Channel channel;
            while ((channel = pool.pollFirst()) != null) {
                size.decrementAndGet();
                if (channel.isOpen() && channel.getConnection() == conn) {
                    return channel;
                }
                closeQuietly(channel);
            }
            Channel created = conn.createChannel();
            if (publisherConfirms) {
                created.confirmSelect();
            }
            return created;
        }

        void release(Channel channel, Connection activeConnection) {
            if (channel == null || !channel.isOpen() || channel.getConnection() != activeConnection) {
                closeQuietly(channel);
                return;
            }
            if (size.incrementAndGet() <= MAX_POOLED_CHANNELS) {
                pool.offerFirst(channel);
            } else {
                size.decrementAndGet();
                closeQuietly(channel);
            }
        }

        void clear() {
            Channel channel;
            while ((channel = pool.pollFirst()) != null) {
                size.decrementAndGet();
                closeQuietly(channel);
            }
        }
    }
}
