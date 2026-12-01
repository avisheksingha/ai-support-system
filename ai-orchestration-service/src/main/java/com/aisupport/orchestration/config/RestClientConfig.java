package com.aisupport.orchestration.config;

import java.net.http.HttpClient;
import java.time.Duration;

import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.boot.restclient.autoconfigure.RestClientBuilderConfigurer;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Scope;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import com.aisupport.common.constants.Correlation;
import com.aisupport.common.constants.HttpHeaders;

@Configuration
public class RestClientConfig {

    @Value("${rest.client.connect-timeout-ms:3000}")
    private long connectTimeoutMs;

    @Value("${rest.client.read-timeout-ms:10000}")
    private long readTimeoutMs;

    private JdkClientHttpRequestFactory createRequestFactory() {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(connectTimeoutMs))
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
        return factory;
    }

    private ClientHttpRequestInterceptor correlationIdInterceptor() {
        return (request, body, execution) -> {
            String correlationId = MDC.get(Correlation.MDC_KEY);
            if (correlationId != null && !correlationId.isBlank()) {
                request.getHeaders().set(HttpHeaders.CORRELATION_ID, correlationId);
            }
            return execution.execute(request, body);
        };
    }

    // 1. Standard Builder (For Eureka & External APIs)
    // Marked as @Primary so Eureka picks this one up and bypasses the LoadBalancer interceptor.
    @Bean
    @Primary
    @Scope(value = ConfigurableBeanFactory.SCOPE_PROTOTYPE)
    RestClient.Builder restClientBuilder(RestClientBuilderConfigurer configurer) {
        return configurer.configure(RestClient.builder())
                .requestFactory(createRequestFactory())
                .requestInterceptor(correlationIdInterceptor());
    }

    // 2. LoadBalanced Builder (For internal microservice calls)
    @Bean
    @LoadBalanced
    @Scope(value = ConfigurableBeanFactory.SCOPE_PROTOTYPE)
    RestClient.Builder loadBalancedRestClientBuilder(RestClientBuilderConfigurer configurer) {
        return configurer.configure(RestClient.builder())
                .requestFactory(createRequestFactory())
                .requestInterceptor(correlationIdInterceptor());
    }
}
