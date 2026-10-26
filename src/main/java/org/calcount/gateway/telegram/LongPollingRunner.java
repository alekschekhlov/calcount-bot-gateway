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
 * Active only in profile {@code local} (the webhook side, {@code WebhookRegistrar}, is {@code !local}): a
 * cluster on a laptop has no public HTTPS address, so Telegram cannot call a webhook. After start it
 * deletes any webhook (a webhook and {@code getUpdates} exclude each other) and polls
 * {@code getUpdates} with a 30 second timeout on a virtual thread, feeding the same {@link UpdateHandler}.
 * Run a single replica: two pollers would split or fight over the updates. The offset is kept in memory
 * only, so a restart can redeliver the last updates, which the deterministic request_id absorbs. A
 * failing update is logged and skipped (the webhook's 500 retry does not exist here).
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

    /** Starts the polling thread once the application is ready. */
    @EventListener(ApplicationReadyEvent.class)
    void start() {
        Thread.ofVirtual().name("telegram-long-polling").start(this::poll);
    }

    /** Stops the loop; it ends after the current poll returns. */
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
