package com.ecommerce.order.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Defines the inbound security behavior for Order Service.
 *
 * The OAuth2 client starter is needed for outbound Order-to-Inventory
 * client-credentials calls. It also places Spring Security on the classpath.
 * Without an explicit inbound policy, Spring Boot falls back to browser-style
 * login behavior and an API call is redirected to {@code /login}.
 *
 * This slice authenticates the outbound call separately. Order's public API
 * remains open until user-facing authentication is designed and enabled.
 */
@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain orderApiSecurityFilterChain(HttpSecurity http) throws Exception {
        http
                // This service currently has no inbound browser/session login.
                .csrf(csrf -> csrf.disable())
                // Keep the existing API contract while outbound auth is added.
                .authorizeHttpRequests(authorize -> authorize
                        .anyRequest().permitAll());

        return http.build();
    }
}
