package com.aisupport.orchestration.config;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.boot.restclient.autoconfigure.RestClientBuilderConfigurer;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.aisupport.common.constants.Correlation;
import com.aisupport.common.constants.HttpHeaders;

class RestClientConfigTest {

    @Test
    void shouldBuildRestClientBuildersWithTimeoutsConfigured() {
        RestClientConfig config = new RestClientConfig();
        ReflectionTestUtils.setField(config, "connectTimeoutMs", 3000L);
        ReflectionTestUtils.setField(config, "readTimeoutMs", 10000L);

        RestClientBuilderConfigurer configurer = mock(RestClientBuilderConfigurer.class);
        when(configurer.configure(any(RestClient.Builder.class))).thenAnswer(inv -> inv.getArgument(0));

        RestClient.Builder standard = config.restClientBuilder(configurer);
        RestClient.Builder loadBalanced = config.loadBalancedRestClientBuilder(configurer);

        assertNotNull(standard.build());
        assertNotNull(loadBalanced.build());
    }

    @Test
    void shouldPropagateCorrelationIdFromMdcOnOutgoingRequests() {
        RestClientConfig config = new RestClientConfig();
        ReflectionTestUtils.setField(config, "connectTimeoutMs", 3000L);
        ReflectionTestUtils.setField(config, "readTimeoutMs", 10000L);

        RestClientBuilderConfigurer configurer = mock(RestClientBuilderConfigurer.class);
        when(configurer.configure(any(RestClient.Builder.class))).thenAnswer(inv -> inv.getArgument(0));

        RestClient.Builder builder = config.loadBalancedRestClientBuilder(configurer);
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        RestClient client = builder.build();

        server.expect(requestTo("http://AI-ANALYSIS-SERVICE/api/internal/analysis/test"))
                .andExpect(header(HttpHeaders.CORRELATION_ID, "corr-abc-123"))
                .andRespond(withSuccess("ok", org.springframework.http.MediaType.TEXT_PLAIN));

        MDC.put(Correlation.MDC_KEY, "corr-abc-123");
        try {
            client.get()
                    .uri("http://AI-ANALYSIS-SERVICE/api/internal/analysis/test")
                    .retrieve()
                    .body(String.class);
        } finally {
            MDC.remove(Correlation.MDC_KEY);
        }

        server.verify();
    }
}
