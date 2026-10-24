package org.calcount.gateway.telegram;

import java.util.List;
import org.calcount.gateway.flow.UpdateHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * The local profile: a cluster on a laptop has no public HTTPS address, so Telegram cannot call a webhook.
 * Long polling with a single replica feeds the same handler.
 */
@Component
@Profile("local")
class LongPollingRunner {

    private static final Logger log = LoggerFactory.getLogger(LongPollingRunner.class);
    private static final int POLL_SECONDS = 30;

    private final TelegramClient telegram;
    private final UpdateHandler handler;
    private volatile boolean running = true;

    LongPollingRunner(TelegramClient telegram, UpdateHandler handler) {
        this.telegram = telegram;
        this.handler = handler;
    }

    @EventListener(ApplicationReadyEvent.class)
    void start() {
        Thread.ofVirtual().name("telegram-long-polling").start(this::poll);
    }

    @EventListener(ContextClosedEvent.class)
    void stop() {
        running = false;
    }

    private void poll() {
        long offset = 0;
        try {
            telegram.deleteWebhook();   // a webhook and getUpdates exclude each other
        } catch (RuntimeException e) {
            log.warn("Could not delete the webhook: {}", e.getMessage());
        }
        while (running) {
            try {
                List<JsonNode> updates = telegram.getUpdates(offset, POLL_SECONDS);
                for (JsonNode update : updates) {
                    offset = Math.max(offset, update.path("update_id").asLong() + 1);
                    try {
                        handler.handle(update);
                    } catch (RuntimeException e) {
                        log.error("Could not handle update {}: {}", update.path("update_id"), e.getMessage());
                    }
                }
            } catch (RuntimeException e) {
                log.warn("getUpdates failed, retrying: {}", e.getMessage());
                pause();
            }
        }
    }

    private static void pause() {
        try {
            Thread.sleep(2_000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
