package com.ecommerce.order.security;

import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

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
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Defines Order's inbound user security separately from its outbound service auth.
 *
 * Order uses OAuth2 client credentials when calling Inventory and Payment. The
 * resource-server configuration below validates user bearer tokens arriving at
 * Order's own API; these are two different directions and token purposes.
 */
@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain orderApiSecurityFilterChain(
            HttpSecurity http,
            @Value("${app.security.enabled:false}") boolean securityEnabled,
            JwtAuthenticationConverter jwtAuthenticationConverter) throws Exception {

        // This API accepts explicit bearer headers, not browser cookie credentials.
        // Disable sessions and browser login so API failures remain 401/403 responses.
        http.csrf(csrf -> csrf.disable())
                .formLogin(form -> form.disable())
                .httpBasic(basic -> basic.disable())
                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.STATELESS));

        if (!securityEnabled) {
            // Preserve the existing local workflow until the identity provider and
            // user token claims are configured for Order.
            http.authorizeHttpRequests(authorize -> authorize.anyRequest().permitAll());
            return http.build();
        }

        http.authorizeHttpRequests(authorize -> authorize
                // Health and Prometheus are read by monitoring, not end users.
                .requestMatchers(HttpMethod.GET,
                        "/actuator/health", "/actuator/health/**", "/actuator/prometheus")
                .permitAll()
                // Viewer, operator and admin users may inspect orders.
                .requestMatchers(HttpMethod.GET, "/api/orders", "/api/orders/**")
                .hasAnyRole("VIEWER", "OPERATOR", "ADMIN")
                // Creating an order changes inventory and payment state, so viewers
                // remain read-only while operators and admins may start the Saga.
                .requestMatchers(HttpMethod.POST, "/api/orders")
                .hasAnyRole("OPERATOR", "ADMIN")
                .anyRequest().denyAll())
                .oauth2ResourceServer(oauth2 -> oauth2
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter)));

        return http.build();
    }

    @Bean
    @ConditionalOnProperty(name = "app.security.enabled", havingValue = "true")
    JwtDecoder jwtDecoder(
            @Value("${app.security.jwt.issuer-uri}") String issuerUri,
            @Value("${app.security.jwt.audience:order-service}") String expectedAudience,
            @Value("${app.security.jwt.provider:keycloak}") String provider,
            @Value("${app.security.jwt.cognito-client-ids:}") String cognitoClientIds) {

        // Discovery supplies the signing keys. The default validator checks the
        // issuer and token lifetime for either provider.
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withIssuerLocation(issuerUri).build();
        OAuth2TokenValidator<Jwt> providerValidator;
        if ("cognito".equalsIgnoreCase(provider)) {
            // Cognito access tokens identify the app with client_id and may not
            // contain aud. Reject ID tokens and clients outside our allowlist.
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
            // Keep the existing Keycloak audience check for local development.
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
    JwtAuthenticationConverter jwtAuthenticationConverter() {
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
        // Support Keycloak realm roles and Cognito groups with one application rule.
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
