package com.aisupport.orchestration.config;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.boot.restclient.autoconfigure.RestClientBuilderConfigurer;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestClient;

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
}
