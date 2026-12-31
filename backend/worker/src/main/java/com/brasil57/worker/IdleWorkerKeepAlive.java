package com.brasil57.worker;

import jakarta.annotation.PreDestroy;
import java.util.concurrent.CountDownLatch;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Keeps the worker container alive cleanly when webhook processing is disabled
 * (matching .NET Host.Run() idle behavior without crash-looping in Docker).
 */
@Component
@ConditionalOnProperty(name = "brasil57.payment.enable-webhook", havingValue = "false", matchIfMissing = true)
public class IdleWorkerKeepAlive implements CommandLineRunner {
    private static final Logger log = LoggerFactory.getLogger(IdleWorkerKeepAlive.class);
    private final CountDownLatch shutdownLatch = new CountDownLatch(1);
    private final boolean keepAlive;

    public IdleWorkerKeepAlive(@Value("${brasil57.worker.keep-alive:true}") boolean keepAlive) {
        this.keepAlive = keepAlive;
    }

    @Override
    public void run(String... args) {
        if (!keepAlive) return;
        log.info("Worker iniciado em modo inativo (Payment:EnableWebhook=false).");
        Thread t = new Thread(() -> {
            try {
                shutdownLatch.await();
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }, "worker-idle-keepalive");
        t.setDaemon(false);
        t.start();
    }

    @PreDestroy
    public void shutdown() {
        shutdownLatch.countDown();
    }
}
