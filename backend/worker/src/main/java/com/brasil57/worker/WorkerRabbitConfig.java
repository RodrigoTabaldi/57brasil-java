package com.brasil57.worker;

import com.brasil57.infrastructure.messaging.PaymentNotificationQueue;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.rabbit.annotation.EnableRabbit;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableRabbit
@ConditionalOnExpression("${brasil57.payment.enable-webhook:false} && !'${brasil57.rabbitmq.host:}'.isBlank()")
public class WorkerRabbitConfig {
    private static final Logger log = LoggerFactory.getLogger(WorkerRabbitConfig.class);

    @Bean
    public ConnectionFactory rabbitConnectionFactory(
            @Value("${brasil57.rabbitmq.host}") String host,
            @Value("${brasil57.rabbitmq.port:5672}") int port,
            @Value("${brasil57.rabbitmq.password:}") String password) {
        CachingConnectionFactory cf = new CachingConnectionFactory(host, port);
        cf.setUsername("brasil57");
        cf.setPassword(password != null ? password : "");
        cf.setConnectionTimeout(2000);
        return cf;
    }

    @Bean
    public Queue paymentNotificationsQueue() {
        return new Queue(PaymentNotificationQueue.QUEUE_NAME, true);
    }

    @Bean
    public SimpleRabbitListenerContainerFactory rabbitListenerContainerFactory(ConnectionFactory connectionFactory) {
        SimpleRabbitListenerContainerFactory factory = new SimpleRabbitListenerContainerFactory();
        factory.setConnectionFactory(connectionFactory);
        factory.setMissingQueuesFatal(false);
        factory.setPrefetchCount(10);
        factory.setConcurrentConsumers(1);
        factory.setMaxConcurrentConsumers(4);
        return factory;
    }

    @Bean
    public PaymentNotificationRabbitListener paymentNotificationRabbitListener(PaymentNotificationWorker worker) {
        return new PaymentNotificationRabbitListener(worker);
    }

    public static class PaymentNotificationRabbitListener {
        private final PaymentNotificationWorker worker;

        public PaymentNotificationRabbitListener(PaymentNotificationWorker worker) {
            this.worker = worker;
        }

        @RabbitListener(queues = PaymentNotificationQueue.QUEUE_NAME)
        public void onNotification(String message) {
            try {
                UUID id = UUID.fromString(message.trim());
                worker.processBatch(id);
            } catch (IllegalArgumentException ex) {
                log.warn("Mensagem inválida na fila payment-notifications: {}", message);
            }
        }
    }
}
