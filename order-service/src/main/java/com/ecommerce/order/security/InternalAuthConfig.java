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
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.util.Assert;
import org.springframework.util.StringUtils;

/**
 * Builds separate Inventory and Payment token registrations when internal auth is enabled.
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
            @Value("${app.internal-auth.scope:inventory.write}") String scope,
            @Value("${app.internal-auth.payment.registration-id:payment-client}") String paymentRegistrationId,
            @Value("${app.internal-auth.payment.scope:payment.read payment.write}") String paymentScope) {

        Assert.hasText(registrationId, "Inventory registration ID must not be blank.");
        Assert.hasText(paymentRegistrationId, "Payment registration ID must not be blank.");
        Assert.isTrue(!registrationId.equals(paymentRegistrationId),
                "Inventory and Payment registration IDs must be different.");
        // Both providers use Order's confidential client. Fail at startup if
        // credentials or the token endpoint were omitted, without logging them.
        Assert.hasText(clientId, "Internal OAuth client ID must not be blank.");
        Assert.hasText(clientSecret, "Internal OAuth client secret must not be blank.");
        Assert.hasText(tokenUri, "Internal OAuth token URI must not be blank.");

        // Both registrations represent Order's machine identity. Different IDs
        // give the authorized-client service separate cache entries for its tokens.
        ClientRegistration inventoryRegistration = createRegistration(
                registrationId, clientId, clientSecret, tokenUri, scope);
        ClientRegistration paymentRegistration = createRegistration(
                paymentRegistrationId, clientId, clientSecret, tokenUri, paymentScope);

        return new InMemoryClientRegistrationRepository(
                inventoryRegistration, paymentRegistration);
    }

    private ClientRegistration createRegistration(
            String registrationId, String clientId, String clientSecret,
            String tokenUri, String scopes) {

        Assert.hasText(scopes, "Requested scopes must not be blank for " + registrationId);

        return ClientRegistration
                .withRegistrationId(registrationId)
                .tokenUri(tokenUri)
                .clientId(clientId)
                .clientSecret(clientSecret)
                // Keycloak and Cognito support client_secret_basic at the token
                // endpoint. Spring sends these credentials over the back channel.
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
                // OAuth2 represents multiple requested scopes as space-separated
                // values. Pass each value separately to Spring's registration builder.
                .scope(StringUtils.tokenizeToStringArray(scopes, " \t\r\n"))
                .build();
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
    InternalBearerTokenInterceptor inventoryBearerTokenInterceptor(
            OAuth2AuthorizedClientManager authorizedClientManager,
            @Value("${app.internal-auth.registration-id:inventory-client}") String registrationId) {

        return new InternalBearerTokenInterceptor(
                authorizedClientManager,
                registrationId);
    }

    @Bean
    InternalBearerTokenInterceptor paymentBearerTokenInterceptor(
            OAuth2AuthorizedClientManager authorizedClientManager,
            @Value("${app.internal-auth.payment.registration-id:payment-client}") String registrationId) {

        return new InternalBearerTokenInterceptor(
                authorizedClientManager,
                registrationId);
    }
}
