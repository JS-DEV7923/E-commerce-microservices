package com.ecommerce.order.security;

import java.io.IOException;

import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;

/**
 * Adds a cached client-credentials token to internal service calls.
 *
 * Inventory and Payment each receive an instance bound to their own registration.
 * The manager caches tokens by registration ID and principal, allowing each
 * downstream client to reuse a token with its configured scopes. Tokens represent
 * Order's machine identity. The public Product REST client has no interceptor.
 */
public class InternalBearerTokenInterceptor implements ClientHttpRequestInterceptor {

    private final OAuth2AuthorizedClientManager authorizedClientManager;
    private final String registrationId;

    public InternalBearerTokenInterceptor(
            OAuth2AuthorizedClientManager authorizedClientManager,
            String registrationId) {

        this.authorizedClientManager = authorizedClientManager;
        this.registrationId = registrationId;
    }

    @Override
    public ClientHttpResponse intercept(
            HttpRequest request,
            byte[] body,
            ClientHttpRequestExecution execution) throws IOException {

        OAuth2AuthorizeRequest authorizeRequest = OAuth2AuthorizeRequest
                .withClientRegistrationId(registrationId)
                .principal("order-service")
                .build();

        OAuth2AuthorizedClient authorizedClient = authorizedClientManager
                .authorize(authorizeRequest);

        if (authorizedClient == null || authorizedClient.getAccessToken() == null) {
            throw new IllegalStateException(
                    "Unable to obtain an internal service token for registration "
                            + registrationId + ".");
        }

        request.getHeaders().setBearerAuth(
                authorizedClient.getAccessToken().getTokenValue());

        return execution.execute(request, body);
    }
}
