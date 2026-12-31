package com.brasil57.worker;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication(scanBasePackages = "com.brasil57")
@EntityScan(basePackages = "com.brasil57.domain")
@EnableJpaRepositories(basePackages = "com.brasil57.infrastructure.repository")
@EnableScheduling
public class Brasil57WorkerApplication {
    public static void main(String[] args) {
        SpringApplication app = new SpringApplication(Brasil57WorkerApplication.class);
        app.setWebApplicationType(WebApplicationType.NONE);
        app.run(args);
    }
}
