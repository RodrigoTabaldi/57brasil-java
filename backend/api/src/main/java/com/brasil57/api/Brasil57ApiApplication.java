package com.brasil57.api;

import com.brasil57.api.seed.BootstrapAdmin;
import com.brasil57.api.seed.CatalogSeed;
import com.brasil57.api.seed.PartTypeSeed;
import java.util.Arrays;
import org.flywaydb.core.Flyway;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@SpringBootApplication(scanBasePackages = "com.brasil57")
@EntityScan(basePackages = "com.brasil57.domain")
@EnableJpaRepositories(basePackages = "com.brasil57.infrastructure.repository")
public class Brasil57ApiApplication {

    public static void main(String[] args) {
        boolean migrateMode = Arrays.asList(args).contains("--migrate");
        SpringApplication app = new SpringApplication(Brasil57ApiApplication.class);
        if (migrateMode) {
            app.setWebApplicationType(WebApplicationType.NONE);
        }
        ConfigurableApplicationContext ctx = app.run(args);
        if (migrateMode) {
            try {
                Flyway flyway = ctx.getBean(Flyway.class);
                flyway.migrate();
                CatalogSeed catalogSeed = ctx.getBean(CatalogSeed.class);
                catalogSeed.ensureDepartments();
                catalogSeed.ensureProducts();
                ctx.getBean(PartTypeSeed.class).ensure();
                ctx.getBean(BootstrapAdmin.class).run();
            } finally {
                ctx.close();
            }
        }
    }
}
