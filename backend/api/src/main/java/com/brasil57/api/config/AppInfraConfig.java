package com.brasil57.api.config;

import com.brasil57.api.security.AdminOwner;
import com.brasil57.api.security.AuthenticatedUser;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import io.lettuce.core.ClientOptions;
import io.lettuce.core.SocketOptions;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.RedisPassword;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.serializer.GenericJackson2JsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializer;
import org.springframework.data.redis.serializer.StringRedisSerializer;
import org.springframework.security.jackson2.SecurityJackson2Modules;
import org.springframework.session.MapSessionRepository;
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;
import org.springframework.session.data.redis.RedisSessionRepository;
import org.springframework.session.web.http.CookieHttpSessionIdResolver;
import org.springframework.session.web.http.DefaultCookieSerializer;
import org.springframework.session.web.http.SessionRepositoryFilter;
import org.springframework.web.filter.ForwardedHeaderFilter;

@Configuration
public class AppInfraConfig {

    @Bean
    public AdminOwner adminOwner(@Value("${brasil57.admin.owner-email:rodrigotabaldi01@gmail.com}") String ownerEmail) {
        return new AdminOwner(ownerEmail);
    }

    @Bean
    public Flyway flyway(@Qualifier("primaryDataSource") DataSource primaryDataSource) {
        return Flyway.configure()
                .dataSource(primaryDataSource)
                .locations("classpath:db/migration")
                .baselineOnMigrate(true)
                .baselineVersion("0")
                .load();
    }

    @Bean
    @ConditionalOnExpression("!'${brasil57.redis.host:}'.isBlank()")
    public LettuceConnectionFactory redisConnectionFactory(
            @Value("${brasil57.redis.host}") String host,
            @Value("${brasil57.redis.port:6379}") int port,
            @Value("${brasil57.redis.password:}") String password) {
        RedisStandaloneConfiguration standalone = new RedisStandaloneConfiguration(host, port);
        if (password != null && !password.isBlank()) {
            standalone.setPassword(RedisPassword.of(password));
        }
        LettuceClientConfiguration clientConfig = LettuceClientConfiguration.builder()
                .commandTimeout(Duration.ofSeconds(1))
                .clientOptions(ClientOptions.builder()
                        .socketOptions(SocketOptions.builder().connectTimeout(Duration.ofSeconds(1)).build())
                        .build())
                .build();
        LettuceConnectionFactory factory = new LettuceConnectionFactory(standalone, clientConfig);
        factory.setValidateConnection(false);
        return factory;
    }

    @Bean
    @ConditionalOnExpression("!'${brasil57.redis.host:}'.isBlank()")
    public StringRedisTemplate stringRedisTemplate(RedisConnectionFactory connectionFactory) {
        return new StringRedisTemplate(connectionFactory);
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.CLASS)
    @JsonIgnoreProperties(ignoreUnknown = true)
    private interface AuthenticatedUserMixin {
        @JsonTypeInfo(use = JsonTypeInfo.Id.NONE)
        @JsonDeserialize(as = ArrayList.class)
        List<String> roles();
    }

    public static RedisSerializer<Object> sessionRedisSerializer() {
        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModules(SecurityJackson2Modules.getModules(AppInfraConfig.class.getClassLoader()));
        mapper.addMixIn(AuthenticatedUser.class, AuthenticatedUserMixin.class);
        return new GenericJackson2JsonRedisSerializer(mapper);
    }

    @Bean
    @ConditionalOnExpression("!'${brasil57.redis.host:}'.isBlank()")
    public SessionRepository<?> redisSessionRepository(RedisConnectionFactory connectionFactory) {
        RedisTemplate<String, Object> template = new RedisTemplate<>();
        template.setConnectionFactory(connectionFactory);
        template.setKeySerializer(new StringRedisSerializer());
        template.setHashKeySerializer(new StringRedisSerializer());
        RedisSerializer<Object> jsonSerializer = sessionRedisSerializer();
        template.setValueSerializer(jsonSerializer);
        template.setHashValueSerializer(jsonSerializer);
        template.afterPropertiesSet();

        RedisSessionRepository repo = new RedisSessionRepository(template);
        repo.setDefaultMaxInactiveInterval(Duration.ofHours(8));
        repo.setRedisKeyNamespace("brasil57:session");
        return repo;
    }

    @Bean
    @ConditionalOnMissingBean(SessionRepository.class)
    public SessionRepository<?> inMemorySessionRepository() {
        MapSessionRepository repo = new MapSessionRepository(new ConcurrentHashMap<>());
        repo.setDefaultMaxInactiveInterval(Duration.ofHours(8));
        return repo;
    }

    @Bean
    public FilterRegistrationBean<SessionRepositoryFilter<? extends Session>> sessionRepositoryFilterRegistration(
            SessionRepository<? extends Session> sessionRepository,
            @Value("${brasil57.environment:Production}") String environment) {
        SessionRepositoryFilter<? extends Session> filter = new SessionRepositoryFilter<>(sessionRepository);
        CookieHttpSessionIdResolver resolver = new CookieHttpSessionIdResolver();
        DefaultCookieSerializer serializer = new DefaultCookieSerializer();
        serializer.setCookieName("BRASIL57_SESSION");
        serializer.setUseHttpOnlyCookie(true);
        serializer.setSameSite("Strict");
        serializer.setCookiePath("/");
        boolean secureAlways = !("Development".equalsIgnoreCase(environment) || "Testing".equalsIgnoreCase(environment));
        serializer.setUseSecureCookie(secureAlways);
        resolver.setCookieSerializer(serializer);
        filter.setHttpSessionIdResolver(resolver);

        FilterRegistrationBean<SessionRepositoryFilter<? extends Session>> reg = new FilterRegistrationBean<>(filter);
        reg.setOrder(Ordered.HIGHEST_PRECEDENCE + 50);
        return reg;
    }

    @Bean
    public FilterRegistrationBean<ForwardedHeaderFilter> forwardedHeaderFilterRegistration() {
        FilterRegistrationBean<ForwardedHeaderFilter> reg = new FilterRegistrationBean<>(new ForwardedHeaderFilter());
        reg.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return reg;
    }
}
