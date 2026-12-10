package com.aisupport.orchestration.infrastructure.client;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.EnableAspectJAutoProxy;
import org.springframework.context.annotation.Import;
import org.springframework.web.client.RestClient;

import com.aisupport.common.event.AnalysisResult;
import com.aisupport.orchestration.domain.model.Result;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.stubbing.Scenario;

import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.common.circuitbreaker.configuration.CommonCircuitBreakerConfigurationProperties.InstanceProperties;
import io.github.resilience4j.common.retry.configuration.CommonRetryConfigurationProperties;
import io.github.resilience4j.spring6.circuitbreaker.configure.CircuitBreakerConfiguration;
import io.github.resilience4j.spring6.circuitbreaker.configure.CircuitBreakerConfigurationProperties;
import io.github.resilience4j.spring6.fallback.configure.FallbackConfiguration;
import io.github.resilience4j.spring6.retry.configure.RetryConfiguration;
import io.github.resilience4j.spring6.retry.configure.RetryConfigurationProperties;
import io.github.resilience4j.spring6.spelresolver.configure.SpelResolverConfiguration;

@SpringBootTest(classes = ResilientAnalysisClientWireMockTest.TestConfig.class)
class ResilientAnalysisClientWireMockTest {

    private static WireMockServer wireMockServer;

    @Autowired
    private AnalysisClient analysisClient;

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    @BeforeAll
    static void startWireMock() {
        wireMockServer = new WireMockServer(wireMockConfig().dynamicPort());
        wireMockServer.start();
    }

    @AfterAll
    static void stopWireMock() {
        if (wireMockServer != null) {
            wireMockServer.stop();
        }
    }

    @BeforeEach
    void resetState() {
        wireMockServer.resetAll();
        circuitBreakerRegistry.circuitBreaker("analysis").reset();
    }

    @Test
    void analyze_shouldRetryTwiceThenSucceed() {
        wireMockServer.stubFor(post(urlEqualTo("/api/internal/analysis/analyze"))
                .inScenario("RetryThenSuccess")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(500))
                .willSetStateTo("Attempt2"));

        wireMockServer.stubFor(post(urlEqualTo("/api/internal/analysis/analyze"))
                .inScenario("RetryThenSuccess")
                .whenScenarioStateIs("Attempt2")
                .willReturn(aResponse().withStatus(500))
                .willSetStateTo("Attempt3"));

        wireMockServer.stubFor(post(urlEqualTo("/api/internal/analysis/analyze"))
                .inScenario("RetryThenSuccess")
                .whenScenarioStateIs("Attempt3")
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"intent\":\"BILLING\",\"sentiment\":\"NEUTRAL\",\"urgency\":\"HIGH\",\"confidenceScore\":0.92,\"keywords\":[],\"suggestedCategory\":\"Billing\"}")));

        Result<AnalysisResult> result = analysisClient.analyze(101L, "Double charged on invoice");

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.getData().intent()).isEqualTo("BILLING");
        wireMockServer.verify(3, postRequestedFor(urlEqualTo("/api/internal/analysis/analyze")));
        assertThat(circuitBreakerRegistry.circuitBreaker("analysis").getMetrics().getNumberOfFailedCalls()).isZero();
    }

    @Test
    void analyze_onPersistentFailure_shouldReturnFallbackAndRecordCircuitBreakerFailure() {
        wireMockServer.stubFor(post(urlEqualTo("/api/internal/analysis/analyze"))
                .willReturn(aResponse().withStatus(500)));

        Result<AnalysisResult> result = analysisClient.analyze(102L, "Service down");

        assertThat(result.isSuccess()).isFalse();
        assertThat(result.getErrorMessage()).contains("Resilience Fallback");
        wireMockServer.verify(3, postRequestedFor(urlEqualTo("/api/internal/analysis/analyze")));
        assertThat(circuitBreakerRegistry.circuitBreaker("analysis").getMetrics().getNumberOfFailedCalls())
                .isGreaterThanOrEqualTo(1);
    }

    @Configuration
    @EnableAspectJAutoProxy
    @Import({
            FallbackConfiguration.class,
            SpelResolverConfiguration.class,
            CircuitBreakerConfiguration.class,
            RetryConfiguration.class
    })
    static class TestConfig {

        @Bean
        CircuitBreakerConfigurationProperties circuitBreakerConfigurationProperties() {
            CircuitBreakerConfigurationProperties props = new CircuitBreakerConfigurationProperties();
            props.setCircuitBreakerAspectOrder(1);
            InstanceProperties analysis = new InstanceProperties();
            analysis.setSlidingWindowSize(4);
            analysis.setMinimumNumberOfCalls(2);
            analysis.setFailureRateThreshold(50f);
            props.getInstances().put("analysis", analysis);
            return props;
        }

        @Bean
        RetryConfigurationProperties retryConfigurationProperties() {
            RetryConfigurationProperties props = new RetryConfigurationProperties();
            props.setRetryAspectOrder(2);
            CommonRetryConfigurationProperties.InstanceProperties analysis =
                    new CommonRetryConfigurationProperties.InstanceProperties();
            analysis.setMaxAttempts(3);
            analysis.setWaitDuration(Duration.ofMillis(10));
            props.getInstances().put("analysis", analysis);
            return props;
        }

        @Bean
        DefaultAnalysisClient defaultAnalysisClient() {
            return new DefaultAnalysisClient(RestClient.builder(), wireMockServer.baseUrl());
        }

        @Bean
        @org.springframework.context.annotation.Primary
        ResilientAnalysisClient resilientAnalysisClient(DefaultAnalysisClient defaultAnalysisClient) {
            return new ResilientAnalysisClient(defaultAnalysisClient);
        }
    }
}
