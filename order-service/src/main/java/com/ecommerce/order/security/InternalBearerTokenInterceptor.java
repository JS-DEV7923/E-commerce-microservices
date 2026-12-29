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
 * The interceptor is attached only to the Inventory RestClient. User-facing
 * Order API requests are not forwarded as service credentials, and Product and
 * Payment calls remain unchanged in this slice.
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
                    "Unable to obtain an internal service token for Inventory Service.");
        }

        request.getHeaders().setBearerAuth(
                authorizedClient.getAccessToken().getTokenValue());

        return execution.execute(request, body);
    }
}
