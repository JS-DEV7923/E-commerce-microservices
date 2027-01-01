package com.ecommerce.product.security;

import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtDecoders;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    /**
     * Defines the HTTP security boundary for Product Service.
     *
     * Security is deliberately feature-flagged during this first learning slice:
     * the service remains compatible with the existing Saga until an issuer URI
     * and a local Keycloak realm or AWS Cognito user pool are configured.
     */
    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            @Value("${app.security.enabled:false}") boolean securityEnabled,
            JwtAuthenticationConverter jwtAuthenticationConverter) throws Exception {

        http.csrf(csrf -> csrf.disable());

        if (!securityEnabled) {
            // This is a temporary rollout switch, not the desired production state.
            // It lets us introduce the security code without breaking current demos.
            http.authorizeHttpRequests(authorize -> authorize
                    .anyRequest().permitAll());

            return http.build();
        }

        // REST APIs do not use browser sessions or form login. Each request must
        // carry its own bearer token, so the server remains stateless.
        http.sessionManagement(session -> session
                .sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(authorize -> authorize
                        // Monitoring must remain available to Prometheus and health
                        // checks even when business endpoints require authentication.
                        .requestMatchers("/actuator/health", "/actuator/prometheus", "/error")
                        .permitAll()
                        // Product reads remain public in this first slice so the
                        // existing Order Saga can continue looking up product data.
                        .requestMatchers(HttpMethod.GET, "/api/products", "/api/products/**")
                        .permitAll()
                        // Mutating the catalogue is an operator/admin action.
                        .requestMatchers(HttpMethod.POST, "/api/products", "/api/products/**")
                        .hasAnyRole("ADMIN", "OPERATOR")
                        .requestMatchers(HttpMethod.PUT, "/api/products", "/api/products/**")
                        .hasAnyRole("ADMIN", "OPERATOR")
                        .requestMatchers(HttpMethod.DELETE, "/api/products", "/api/products/**")
                        .hasAnyRole("ADMIN", "OPERATOR")
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth2 -> oauth2
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter)));

        return http.build();
    }

    @Bean
    @ConditionalOnProperty(name = "app.security.enabled", havingValue = "true")
    JwtDecoder jwtDecoder(
            @Value("${app.security.jwt.issuer-uri}") String issuerUri,
            @Value("${app.security.jwt.provider:keycloak}") String provider,
            @Value("${app.security.jwt.cognito-client-ids:}") String cognitoClientIds) {

        if ("keycloak".equalsIgnoreCase(provider)) {
            // Preserve the existing local OIDC validation behavior.
            return JwtDecoders.fromIssuerLocation(issuerUri);
        }
        if (!"cognito".equalsIgnoreCase(provider)) {
            throw new IllegalStateException("Unsupported JWT provider: " + provider);
        }

        Set<String> allowedClients = Arrays.stream(cognitoClientIds.split(","))
                .map(String::trim)
                .filter(id -> !id.isEmpty())
                .collect(Collectors.toSet());
        if (allowedClients.isEmpty()) {
            throw new IllegalStateException("Cognito client IDs must be configured");
        }

        // Cognito access tokens identify the app with client_id and can omit aud.
        // Reject ID tokens before mapping groups to application roles.
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withIssuerLocation(issuerUri).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(issuerUri), jwt -> {
                    String clientId = jwt.getClaimAsString("client_id");
                    if ("access".equals(jwt.getClaimAsString("token_use"))
                            && clientId != null && allowedClients.contains(clientId)) {
                        return OAuth2TokenValidatorResult.success();
                    }
                    return OAuth2TokenValidatorResult.failure(new OAuth2Error(
                            "invalid_token", "Expected an access token from an approved Cognito client", null));
                }));
        return decoder;
    }

    @Bean
    JwtAuthenticationConverter jwtAuthenticationConverter() {
        // Spring already understands scope-based authorities. We keep those and
        // add role claims from both identity providers used by this project.
        JwtGrantedAuthoritiesConverter scopeAuthorities = new JwtGrantedAuthoritiesConverter();
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();

        converter.setJwtGrantedAuthoritiesConverter(jwt -> {
            Set<GrantedAuthority> authorities = new HashSet<>(scopeAuthorities.convert(jwt));

            addRoles(authorities, jwt.getClaim("realm_access"));
            addRoles(authorities, jwt.getClaim("cognito:groups"));
            addRoles(authorities, jwt.getClaim("roles"));

            return authorities;
        });

        return converter;
    }

    private void addRoles(Set<GrantedAuthority> authorities, Object claim) {
        // Keycloak nests realm roles under realm_access.roles, while Cognito
        // normally exposes groups under cognito:groups. Supporting both claims
        // keeps authorization rules provider-neutral.
        if (claim instanceof Map<?, ?> realmAccess) {
            addRoles(authorities, realmAccess.get("roles"));
            return;
        }

        if (claim instanceof Collection<?> roles) {
            roles.stream()
                    .map(Object::toString)
                    .map(role -> role.toUpperCase(Locale.ROOT))
                    .map(role -> role.startsWith("ROLE_") ? role : "ROLE_" + role)
                    .map(SimpleGrantedAuthority::new)
                    .forEach(authorities::add);
        }
    }
}
