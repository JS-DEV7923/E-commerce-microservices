
package com.ecommerce.order.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import com.ecommerce.order.security.InternalBearerTokenInterceptor;

import java.time.Duration;

@Configuration
public class RestClientConfig {

    private SimpleClientHttpRequestFactory createRequestFactory() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();

        factory.setConnectTimeout(Duration.ofSeconds(2));
        factory.setReadTimeout(Duration.ofSeconds(5));

        return factory;
    }

    @Bean
    public RestClient productRestClient(
            @Value("${services.product.base-url}") String baseUrl) {

        return RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(createRequestFactory())
                .build();
    }

    @Bean
    public RestClient inventoryRestClient(
            @Value("${services.inventory.base-url}") String baseUrl,
            @Qualifier("inventoryBearerTokenInterceptor")
            ObjectProvider<InternalBearerTokenInterceptor> tokenInterceptor) {

        RestClient.Builder builder = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(createRequestFactory());

        // When internal auth is disabled, no interceptor bean exists and the
        // current unauthenticated Saga behavior is preserved.
        tokenInterceptor.ifAvailable(builder::requestInterceptor);

        return builder.build();
    }

    @Bean
    public RestClient paymentRestClient(
            @Value("${services.payment.base-url}") String baseUrl,
            @Qualifier("paymentBearerTokenInterceptor")
            ObjectProvider<InternalBearerTokenInterceptor> tokenInterceptor) {

        RestClient.Builder builder = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(createRequestFactory());

        // The qualifier selects the Payment registration's token. ObjectProvider
        // also allows this client to start when internal authentication is disabled.
        tokenInterceptor.ifAvailable(builder::requestInterceptor);

        return builder.build();
    }
}
