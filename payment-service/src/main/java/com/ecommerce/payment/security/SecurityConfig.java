package com.ecommerce.payment.security;

import java.util.List;

import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            @Value("${app.security.enabled:false}") boolean securityEnabled) throws Exception {

        // This API accepts explicit bearer headers, not browser cookie credentials.
        // Avoid login redirects and HTTP sessions; authenticate each request's token.
        http.csrf(csrf -> csrf.disable())
                .formLogin(form -> form.disable())
                .httpBasic(basic -> basic.disable())
                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.STATELESS));

        if (!securityEnabled) {
            // Keep the staged rollout compatible until the provider is configured.
            http.authorizeHttpRequests(authorize -> authorize.anyRequest().permitAll());
            return http.build();
        }

        http.authorizeHttpRequests(authorize -> authorize
                // Preserve application error responses on internal error dispatches.
                .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                // Monitoring uses the separate management port and network controls.
                .requestMatchers(HttpMethod.GET,
                        "/actuator/health", "/actuator/health/**", "/actuator/prometheus")
                .permitAll()
                // Spring maps the token's scope values to SCOPE_ authorities.
                .requestMatchers(HttpMethod.GET, "/api/payments/*")
                .hasAuthority("SCOPE_payment.read")
                .requestMatchers(HttpMethod.POST,
                        "/api/payments", "/api/payments/*/authorize")
                .hasAuthority("SCOPE_payment.write")
                // Separate permissions prevent Order's normal Saga token from
                // capturing or refunding funds merely because it can create a payment.
                .requestMatchers(HttpMethod.POST, "/api/payments/*/capture")
                .hasAuthority("SCOPE_payment.capture")
                .requestMatchers(HttpMethod.POST, "/api/payments/*/refund")
                .hasAuthority("SCOPE_payment.refund")
                .anyRequest().denyAll())
                // Bearer authentication returns 401 for missing/invalid tokens;
                // an authenticated caller lacking the required scope receives 403.
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt -> {}));

        return http.build();
    }

    @Bean
    @ConditionalOnProperty(name = "app.security.enabled", havingValue = "true")
    JwtDecoder jwtDecoder(
            @Value("${app.security.jwt.issuer-uri}") String issuerUri,
            @Value("${app.security.jwt.audience:payment-service}") String expectedAudience) {

        // Discover the provider's public keys and validate signature, issuer and
        // token lifetime. The audience check ensures this token was intended for
        // Payment Service, not merely issued by the same identity provider.
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withIssuerLocation(issuerUri).build();
        OAuth2TokenValidator<Jwt> audienceValidator = new JwtClaimValidator<List<String>>(
                "aud",
                audiences -> audiences != null && audiences.contains(expectedAudience));

        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(issuerUri), audienceValidator));
        return decoder;
    }
}
