package com.ecommerce.order.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.client.AuthorizedClientServiceOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.InMemoryOAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientProvider;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientProviderBuilder;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;

/**
 * Builds the machine-to-machine OAuth2 client only when internal auth is enabled.
 *
 * Keycloak and Cognito both expose a token endpoint, so the rest of Order Service
 * does not need to know which identity provider issued the token.
 */
@Configuration
@ConditionalOnProperty(name = "app.internal-auth.enabled", havingValue = "true")
public class InternalAuthConfig {

    @Bean
    ClientRegistrationRepository internalClientRegistrationRepository(
            @Value("${app.internal-auth.registration-id:inventory-client}") String registrationId,
            @Value("${app.internal-auth.client-id}") String clientId,
            @Value("${app.internal-auth.client-secret}") String clientSecret,
            @Value("${app.internal-auth.token-uri}") String tokenUri,
            @Value("${app.internal-auth.scope:inventory.write}") String scope) {

        ClientRegistration registration = ClientRegistration
                .withRegistrationId(registrationId)
                .tokenUri(tokenUri)
                .clientId(clientId)
                .clientSecret(clientSecret)
                .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
                .scope(scope)
                .build();

        return new InMemoryClientRegistrationRepository(registration);
    }

    @Bean
    OAuth2AuthorizedClientService internalAuthorizedClientService(
            ClientRegistrationRepository clientRegistrationRepository) {

        return new InMemoryOAuth2AuthorizedClientService(clientRegistrationRepository);
    }

    @Bean
    OAuth2AuthorizedClientManager internalAuthorizedClientManager(
            ClientRegistrationRepository clientRegistrationRepository,
            OAuth2AuthorizedClientService authorizedClientService) {

        OAuth2AuthorizedClientProvider authorizedClientProvider =
                OAuth2AuthorizedClientProviderBuilder.builder()
                        .clientCredentials()
                        .build();

        AuthorizedClientServiceOAuth2AuthorizedClientManager manager =
                new AuthorizedClientServiceOAuth2AuthorizedClientManager(
                        clientRegistrationRepository,
                        authorizedClientService);

        manager.setAuthorizedClientProvider(authorizedClientProvider);
        return manager;
    }

    @Bean
    InternalBearerTokenInterceptor internalBearerTokenInterceptor(
            OAuth2AuthorizedClientManager authorizedClientManager,
            @Value("${app.internal-auth.registration-id:inventory-client}") String registrationId) {

        return new InternalBearerTokenInterceptor(
                authorizedClientManager,
                registrationId);
    }
}
