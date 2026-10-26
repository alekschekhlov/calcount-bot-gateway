package org.calcount.gateway.kafka;

import io.micrometer.core.instrument.MeterRegistry;
import org.calcount.gateway.food.FoodServiceClient;
import org.calcount.gateway.render.Rendered;
import org.calcount.gateway.render.ResultRenderer;
import org.calcount.gateway.telegram.OutgoingMessage;
import org.calcount.gateway.telegram.TelegramClient;
import org.calcount.gateway.telegram.TelegramRejectedException;
import org.calcount.messages.MealResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Sends a result to the user once. Telegram sendMessage has no idempotency key, so a redelivered result
 * would send a second reply; food-service remembers which replies went out (GET and PUT /replies). A
 * duplicate is possible only if the pod dies between sending and marking: at-least-once, chosen over losing
 * a reply.
 */
@Component
public class ResultSender {

    private static final Logger log = LoggerFactory.getLogger(ResultSender.class);

    private final FoodServiceClient food;
    private final TelegramClient telegram;
    private final ResultRenderer renderer;
    private final MeterRegistry metrics;

    ResultSender(FoodServiceClient food, TelegramClient telegram, ResultRenderer renderer, MeterRegistry metrics) {
        this.food = food;
        this.telegram = telegram;
        this.renderer = renderer;
        this.metrics = metrics;
    }

    /**
     * Sends the reply for a result unless it was sent already. A reply Telegram refuses (user blocked the
     * bot, chat deleted) is counted and still marked as sent, because retrying would loop for ever.
     *
     * @param result the worker's result; {@code client.chat_id} is the chat and
     *               {@code client.reply_to_message_id} (optional, ignored if not a number) the message to reply to
     * @throws org.calcount.gateway.food.FoodServiceUnavailableException if food-service cannot be asked or told
     * @throws org.calcount.gateway.telegram.TelegramUnavailableException if Telegram is down or throttling;
     *         both are retried by the Kafka error handler
     */
    public void send(MealResult result) {
        if (food.replySent(result.requestId())) {
            metrics.counter("gateway.replies", "outcome", "duplicate").increment();
            log.info("Reply to {} was already sent: skipped", result.requestId());
            return;
        }
        Rendered out = renderer.render(result);
        long chatId = Long.parseLong(result.client().chatId());
        Long replyTo = parse(result.client().replyToMessageId());
        try {
            telegram.sendMessage(new OutgoingMessage(chatId, out.text(), replyTo, out.keyboard(), out.forceReply()));
            metrics.counter("gateway.replies", "outcome", "sent", "status", result.status().wire()).increment();
        } catch (TelegramRejectedException e) {
            // The user blocked the bot or deleted the chat: retrying would loop for ever.
            metrics.counter("gateway.replies", "outcome", "rejected").increment();
            log.warn("Telegram refused the reply to {}: {}", result.requestId(), e.getMessage());
        }
        food.markReplySent(result.requestId());
    }

    /** The id as a number, or null when absent or not numeric. */
    private static Long parse(String id) {
        try {
            return id == null ? null : Long.parseLong(id);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
