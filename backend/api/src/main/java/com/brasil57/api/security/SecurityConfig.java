package com.brasil57.api.security;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    public SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            AdminOwner adminOwner,
            @Value("${brasil57.environment:Production}") String environment,
            @Value("${brasil57.admin.local-without-mfa:false}") boolean localWithoutMfa,
            SecurityStampValidationFilter securityStampValidationFilter,
            NoStoreCacheHeaderFilter noStoreCacheHeaderFilter,
            MaxRequestBodySizeFilter maxRequestBodySizeFilter,
            RateLimitingFilter rateLimitingFilter,
            SecurityContextRepository securityContextRepository) throws Exception {

        boolean allowLocalAdminNoMfa = "Development".equalsIgnoreCase(environment) && localWithoutMfa;

        http
            .csrf(AbstractHttpConfigurer::disable)
            .formLogin(AbstractHttpConfigurer::disable)
            .httpBasic(AbstractHttpConfigurer::disable)
            .logout(AbstractHttpConfigurer::disable)
            .securityContext(sc -> sc.securityContextRepository(securityContextRepository))
            .exceptionHandling(eh -> eh
                .authenticationEntryPoint((req, res, ex) -> res.setStatus(HttpServletResponse.SC_UNAUTHORIZED))
                .accessDeniedHandler((req, res, ex) -> res.setStatus(HttpServletResponse.SC_FORBIDDEN))
            )
            .authorizeHttpRequests(auth -> auth
                // Public health & docs
                .requestMatchers("/health/**", "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                // Public catalog, part-types, vehicles, taxonomy, visits, webhooks
                .requestMatchers(HttpMethod.GET,
                        "/api/v1/catalog-items/**",
                        "/api/v1/part-types/**",
                        "/api/v1/vehicles/**",
                        "/api/v1/categories",
                        "/api/v1/brands",
                        "/api/v1/products/**").permitAll()
                .requestMatchers(HttpMethod.POST,
                        "/api/v1/visits",
                        "/api/v1/products/*/shipping-quote",
                        "/api/v1/payments/mercado-pago/webhooks",
                        "/api/v1/account/register",
                        "/api/v1/account/login",
                        "/api/v1/account/forgot-password",
                        "/api/v1/account/reset-password",
                        "/api/v1/admin/session").permitAll()
                // Admin identity (authenticated + Administrator + owner)
                .requestMatchers(HttpMethod.GET, "/api/v1/admin/identity")
                    .access((a, ctx) -> new AuthorizationDecision(isAdminOwner(a.get(), adminOwner)))
                // Admin MFA setup (authenticated + Administrator + owner + admin_setup)
                .requestMatchers("/api/v1/admin/mfa/**")
                    .access((a, ctx) -> new AuthorizationDecision(isAdminSetup(a.get(), adminOwner)))
                // All other admin routes (authenticated + Administrator + owner + admin_mfa unless local dev exception)
                .requestMatchers("/api/v1/admin/**")
                    .access((a, ctx) -> new AuthorizationDecision(isProtectedAdmin(a.get(), adminOwner, allowLocalAdminNoMfa)))
                // Authenticated customer routes
                .requestMatchers(
                        "/api/v1/account/me",
                        "/api/v1/account/logout",
                        "/api/v1/account/addresses/**",
                        "/api/v1/cart/**",
                        "/api/v1/checkout/quote",
                        "/api/v1/orders/**",
                        "/api/v1/products/*/purchase-requests",
                        "/api/v1/part-types/*/purchase-requests").authenticated()
                .anyRequest().permitAll()
            )
            .addFilterBefore(maxRequestBodySizeFilter, UsernamePasswordAuthenticationFilter.class)
            .addFilterBefore(noStoreCacheHeaderFilter, UsernamePasswordAuthenticationFilter.class)
            .addFilterAfter(securityStampValidationFilter, UsernamePasswordAuthenticationFilter.class)
            .addFilterAfter(rateLimitingFilter, SecurityStampValidationFilter.class);

        return http.build();
    }

    private static boolean isAdminOwner(Authentication auth, AdminOwner owner) {
        if (auth == null || !auth.isAuthenticated()) return false;
        if (!(auth.getPrincipal() instanceof AuthenticatedUser user)) return false;
        return user.hasRole("Administrator") && owner.matches(user.email());
    }

    private static boolean isAdminSetup(Authentication auth, AdminOwner owner) {
        if (!isAdminOwner(auth, owner)) return false;
        AuthenticatedUser user = (AuthenticatedUser) auth.getPrincipal();
        return user.adminSetup();
    }

    private static boolean isProtectedAdmin(Authentication auth, AdminOwner owner, boolean allowLocalNoMfa) {
        if (!isAdminOwner(auth, owner)) return false;
        AuthenticatedUser user = (AuthenticatedUser) auth.getPrincipal();
        return allowLocalNoMfa || user.adminMfa();
    }
}
