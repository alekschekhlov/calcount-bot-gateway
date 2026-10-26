package org.calcount.gateway;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings under the {@code gateway.*} prefix (environment variables are mapped in application.yml).
 *
 * @param telegram           Bot API connection and webhook settings
 * @param foodService        where food-service lives
 * @param labelPhotosEnabled show the "Not this product" button and accept label photos; default
 *                           {@code false}, off until the label photo flow exists in food-service and the worker
 */
@ConfigurationProperties("gateway")
public record GatewayProperties(
        @DefaultValue Telegram telegram,
        @DefaultValue FoodService foodService,
        @DefaultValue("false") boolean labelPhotosEnabled) {

    /**
     * Telegram settings.
     *
     * @param baseUrl       Bot API root; default {@code https://api.telegram.org} ({@code TELEGRAM_BASE_URL},
     *                      overridden in tests to point at WireMock)
     * @param botToken      bot token ({@code TELEGRAM_BOT_TOKEN}, secret); default empty
     * @param webhookSecret the {@code secret_token} given to {@code setWebhook} and expected in the
     *                      {@code X-Telegram-Bot-Api-Secret-Token} header ({@code TELEGRAM_WEBHOOK_SECRET},
     *                      secret). Empty by default, which makes the webhook refuse every request
     * @param webhookUrl    public HTTPS URL registered at start ({@code TELEGRAM_WEBHOOK_URL}); empty
     *                      (default) skips the registration
     */
    public record Telegram(
            @DefaultValue("https://api.telegram.org") String baseUrl,
            @DefaultValue("") String botToken,
            @DefaultValue("") String webhookSecret,
            @DefaultValue("") String webhookUrl) {}

    /**
     * food-service settings.
     *
     * @param baseUrl base URL without a trailing slash ({@code FOOD_SERVICE_URL}); default
     *                {@code http://localhost:8080}
     */
    public record FoodService(@DefaultValue("http://localhost:8080") String baseUrl) {}
}
