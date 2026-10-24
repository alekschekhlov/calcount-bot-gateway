package org.calcount.gateway;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * labelPhotosEnabled: show the "Not this product" button and accept label photos. Off until the label
 * photo flow exists in food-service and the worker.
 */
@ConfigurationProperties("gateway")
public record GatewayProperties(
        @DefaultValue Telegram telegram,
        @DefaultValue FoodService foodService,
        @DefaultValue("false") boolean labelPhotosEnabled) {

    public record Telegram(
            @DefaultValue("https://api.telegram.org") String baseUrl,
            @DefaultValue("") String botToken,
            @DefaultValue("") String webhookSecret,
            @DefaultValue("") String webhookUrl) {}

    public record FoodService(@DefaultValue("http://localhost:8080") String baseUrl) {}
}
