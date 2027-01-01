package com.ecommerce.payment.security;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            @Value("${app.security.enabled:false}") boolean securityEnabled,
            JwtAuthenticationConverter jwtAuthenticationConverter) throws Exception {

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
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt ->
                        jwt.jwtAuthenticationConverter(jwtAuthenticationConverter)));

        return http.build();
    }

    @Bean
    @ConditionalOnProperty(name = "app.security.enabled", havingValue = "true")
    JwtDecoder jwtDecoder(
            @Value("${app.security.jwt.issuer-uri}") String issuerUri,
            @Value("${app.security.jwt.audience:payment-service}") String expectedAudience,
            @Value("${app.security.jwt.provider:keycloak}") String provider,
            @Value("${app.security.jwt.cognito-client-ids:}") String cognitoClientIds) {

        // Discover signing keys and validate issuer and lifetime for both providers.
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withIssuerLocation(issuerUri).build();
        OAuth2TokenValidator<Jwt> providerValidator;
        if ("cognito".equalsIgnoreCase(provider)) {
            // Cognito access tokens can omit aud. Require an approved client
            // and reject ID tokens before checking payment permissions.
            Set<String> allowedClients = Arrays.stream(cognitoClientIds.split(","))
                    .map(String::trim)
                    .filter(id -> !id.isEmpty())
                    .collect(Collectors.toSet());
            if (allowedClients.isEmpty()) {
                throw new IllegalStateException("Cognito client IDs must be configured");
            }
            providerValidator = jwt -> {
                String clientId = jwt.getClaimAsString("client_id");
                if ("access".equals(jwt.getClaimAsString("token_use"))
                        && clientId != null && allowedClients.contains(clientId)) {
                    return OAuth2TokenValidatorResult.success();
                }
                return OAuth2TokenValidatorResult.failure(new OAuth2Error(
                        "invalid_token", "Expected an access token from an approved Cognito client", null));
            };
        } else if ("keycloak".equalsIgnoreCase(provider)) {
            providerValidator = new JwtClaimValidator<List<String>>(
                    "aud", audiences -> audiences != null && audiences.contains(expectedAudience));
        } else {
            throw new IllegalStateException("Unsupported JWT provider: " + provider);
        }

        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(issuerUri), providerValidator));
        return decoder;
    }

    @Bean
    JwtAuthenticationConverter jwtAuthenticationConverter(
            @Value("${app.security.jwt.provider:keycloak}") String provider) {
        JwtGrantedAuthoritiesConverter scopes = new JwtGrantedAuthoritiesConverter();
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt -> {
            Set<GrantedAuthority> authorities = new HashSet<>(scopes.convert(jwt));
            if ("cognito".equalsIgnoreCase(provider)) {
                // Translate only the Cognito scopes used by the order Saga.
                // Capture and refund still require their own permissions.
                if (authorities.contains(new SimpleGrantedAuthority("SCOPE_payment-service/read"))) {
                    authorities.add(new SimpleGrantedAuthority("SCOPE_payment.read"));
                }
                if (authorities.contains(new SimpleGrantedAuthority("SCOPE_payment-service/write"))) {
                    authorities.add(new SimpleGrantedAuthority("SCOPE_payment.write"));
                }
            }
            return authorities;
        });
        return converter;
    }
}
