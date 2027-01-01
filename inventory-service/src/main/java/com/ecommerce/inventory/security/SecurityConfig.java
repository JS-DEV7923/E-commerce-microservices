package com.ecommerce.inventory.security;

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
@EnableMethodSecurity
public class SecurityConfig {

    /**
     * Protects administrative inventory writes and internal Saga operations.
     * The feature flag lets us introduce validation before enabling it in a
     * running environment.
     */
    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            @Value("${app.security.enabled:false}") boolean securityEnabled,
            JwtAuthenticationConverter jwtAuthenticationConverter) throws Exception {

        http.csrf(csrf -> csrf.disable());

        if (!securityEnabled) {
            // Preserve the existing Saga while the Order Service client is being
            // configured with its machine identity.
            http.authorizeHttpRequests(authorize -> authorize
                    .anyRequest().permitAll());

            return http.build();
        }

        http.sessionManagement(session -> session
                .sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(authorize -> authorize
                        // Prometheus and health checks must remain readable.
                        .requestMatchers("/actuator/health", "/actuator/prometheus", "/error")
                        .permitAll()
                        // Reads remain public in this first Inventory slice.
                        .requestMatchers(HttpMethod.GET, "/api/inventory", "/api/inventory/**")
                        .permitAll()
                        // Only the Order Service machine identity may reserve or
                        // release stock on behalf of the Saga.
                        .requestMatchers(
                                HttpMethod.POST,
                                "/api/inventory/*/reserve",
                                "/api/inventory/*/release")
                        .hasAuthority("SCOPE_inventory.write")
                        // Inventory creation is an operator/admin action.
                        .requestMatchers(HttpMethod.POST, "/api/inventory")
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
            @Value("${app.security.jwt.audience:inventory-service}") String expectedAudience,
            @Value("${app.security.jwt.provider:keycloak}") String provider,
            @Value("${app.security.jwt.cognito-client-ids:}") String cognitoClientIds) {

        // Discovery supplies signing keys. The default validator checks issuer
        // and token lifetime for both providers.
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withIssuerLocation(issuerUri).build();
        OAuth2TokenValidator<Jwt> providerValidator;
        if ("cognito".equalsIgnoreCase(provider)) {
            // Cognito access tokens can omit aud. Require an approved app client
            // and reject ID tokens before evaluating API permissions.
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
            providerValidator = new JwtClaimValidator<java.util.List<String>>(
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
        JwtGrantedAuthoritiesConverter scopeAuthorities = new JwtGrantedAuthoritiesConverter();
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();

        converter.setJwtGrantedAuthoritiesConverter(jwt -> {
            Set<GrantedAuthority> authorities = new HashSet<>(scopeAuthorities.convert(jwt));

            // Map only the exact Cognito API scope to the existing Saga permission.
            if ("cognito".equalsIgnoreCase(provider)
                    && authorities.contains(new SimpleGrantedAuthority("SCOPE_inventory-service/write"))) {
                authorities.add(new SimpleGrantedAuthority("SCOPE_inventory.write"));
            }

            addRoles(authorities, jwt.getClaim("realm_access"));
            addRoles(authorities, jwt.getClaim("cognito:groups"));
            addRoles(authorities, jwt.getClaim("roles"));

            return authorities;
        });

        return converter;
    }

    private void addRoles(Set<GrantedAuthority> authorities, Object claim) {
        // Reuse the same Keycloak and Cognito role mapping as Product Service.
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
