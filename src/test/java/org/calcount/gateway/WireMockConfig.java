package org.calcount.gateway;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;

/** One WireMock server stands in for Telegram and food-service: no real network in tests. */
@TestConfiguration(proxyBeanMethods = false)
public class WireMockConfig {

    @Bean(destroyMethod = "stop")
    WireMockServer wireMockServer() {
        WireMockServer server = new WireMockServer(WireMockConfiguration.options().dynamicPort());
        server.start();
        return server;
    }

    @Bean
    DynamicPropertyRegistrar externalServices(WireMockServer server) {
        return registry -> {
            registry.add("gateway.telegram.base-url", server::baseUrl);
            registry.add("gateway.food-service.base-url", server::baseUrl);
        };
    }
}
