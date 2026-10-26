package org.calcount.gateway.telegram;

import org.calcount.gateway.GatewayProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Registers the webhook at start (setWebhook is idempotent by nature), with the configured secret and only
 * the {@code message} and {@code callback_query} update types. Skipped when no URL is configured. Active
 * in every profile except {@code local}, which uses long polling instead ({@code LongPollingRunner}).
 */
@Component
@Profile("!local")
class WebhookRegistrar implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(WebhookRegistrar.class);

    private final TelegramClient telegram;
    private final GatewayProperties properties;

    WebhookRegistrar(TelegramClient telegram, GatewayProperties properties) {
        this.telegram = telegram;
        this.properties = properties;
    }

    /** A failure is logged, not thrown: the pod must stay up and the next start registers again. */
    @Override
    public void run(ApplicationArguments args) {
        var config = properties.telegram();
        if (config.webhookUrl().isBlank()) {
            log.info("TELEGRAM_WEBHOOK_URL is not set: the webhook is not registered");
            return;
        }
        try {
            telegram.setWebhook(config.webhookUrl(), config.webhookSecret());
            log.info("Webhook registered at {}", config.webhookUrl());
        } catch (RuntimeException e) {
            // Keep running: the pod must not crash-loop because Telegram is briefly unreachable.
            log.error("Could not register the webhook: {}", e.getMessage());
        }
    }
}
