package com.ecommerce.inventory.security;

import java.util.Collection;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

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
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtDecoders;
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
            @Value("${app.security.jwt.issuer-uri}") String issuerUri) {

        // The issuer metadata supplies the provider's signing-key location and
        // lets Spring validate issuer, signature and token lifetime.
        return JwtDecoders.fromIssuerLocation(issuerUri);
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
