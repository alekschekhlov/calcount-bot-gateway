package org.calcount.gateway.flow;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import org.calcount.gateway.barcode.BarcodeDetector;
import org.calcount.gateway.barcode.PhotoBarcodeReader;
import org.calcount.gateway.command.CommandHandler;
import org.calcount.gateway.food.Dtos.UserInfo;
import org.calcount.gateway.food.FoodServiceClient;
import org.calcount.gateway.food.FoodServiceRejectedException;
import org.calcount.gateway.food.FoodServiceUnavailableException;
import org.calcount.gateway.kafka.PublishFailedException;
import org.calcount.gateway.kafka.RequestPublisher;
import org.calcount.gateway.render.Messages;
import org.calcount.gateway.telegram.Ctx;
import org.calcount.gateway.telegram.IncomingUpdate;
import org.calcount.gateway.telegram.OutgoingMessage;
import org.calcount.gateway.telegram.TelegramClient;
import org.calcount.gateway.telegram.TelegramRejectedException;
import org.calcount.gateway.telegram.TelegramUnavailableException;
import org.calcount.gateway.telegram.UpdateParser;
import org.calcount.messages.MealRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * One Telegram update in, one effect out: a command is answered at once, a callback or a typed weight
 * continues the barcode flow, everything else is classified (text, photo or barcode) and published to
 * Kafka. A failed publish is thrown, so the webhook answers 500 and Telegram delivers the update again;
 * the deterministic request_id makes that harmless.
 *
 * <p>Called from {@code WebhookController} (webhook) and {@code LongPollingRunner} (profile {@code local}).
 */
@Component
public class UpdateHandler {

    private static final Logger log = LoggerFactory.getLogger(UpdateHandler.class);
    private static final Set<String> LANGUAGES = Set.of("ru", "es", "en");
    private static final String DEFAULT_LANGUAGE = "ru";

    private final FoodServiceClient food;
    private final TelegramClient telegram;
    private final RequestPublisher publisher;
    private final RequestFactory requests;
    private final PhotoBarcodeReader barcodeReader;
    private final CommandHandler commands;
    private final BarcodeFlow barcodeFlow;
    private final Messages messages;

    UpdateHandler(FoodServiceClient food, TelegramClient telegram, RequestPublisher publisher, RequestFactory requests,
            PhotoBarcodeReader barcodeReader, CommandHandler commands, BarcodeFlow barcodeFlow, Messages messages) {
        this.food = food;
        this.telegram = telegram;
        this.publisher = publisher;
        this.requests = requests;
        this.barcodeReader = barcodeReader;
        this.commands = commands;
        this.barcodeFlow = barcodeFlow;
        this.messages = messages;
    }

    /**
     * Handles one raw Telegram Update. Updates the bot does not use (not a private-chat message or button
     * tap, or from a bot) are ignored. Failures of food-service or Telegram are answered to the user with
     * an apology and do not propagate. Clears the logging MDC when done.
     *
     * @param rawUpdate the Update JSON as received
     * @throws PublishFailedException Kafka did not acknowledge: answer 500 so Telegram retries
     */
    public void handle(JsonNode rawUpdate) {
        Optional<IncomingUpdate> update = UpdateParser.parse(rawUpdate);
        if (update.isEmpty()) {
            return;
        }
        try {
            if (update.get().message() != null) {
                onMessage(update.get().message());
            } else {
                onCallback(update.get().callback());
            }
        } finally {
            MDC.clear();
        }
    }

    private void onMessage(IncomingUpdate.Message message) {
        UserInfo user;
        try {
            user = resolve(message.fromId(), message.languageCode());
        } catch (FoodServiceUnavailableException e) {
            apologize(message.chatId(), message.messageId(), message.languageCode(), "unavailable", e);
            return;
        }
        MDC.put("user_id", String.valueOf(user.id()));
        Ctx ctx = new Ctx(user, message.chatId(), message.messageId());
        typing(message.chatId());
        guard(ctx, () -> {
            String text = message.text();
            if (text != null && text.startsWith("/")) {
                commands.handle(ctx, text);
            } else if (!barcodeFlow.onReply(ctx, message)) {
                publisher.publish(classify(ctx, message));
            }
        });
    }

    private void onCallback(IncomingUpdate.Callback callback) {
        UserInfo user;
        try {
            user = resolve(callback.fromId(), callback.languageCode());
        } catch (FoodServiceUnavailableException e) {
            telegram.answerCallbackQuery(callback.id(), messages.get(callback.languageCode(), "unavailable"));
            return;
        }
        MDC.put("user_id", String.valueOf(user.id()));
        guard(new Ctx(user, callback.chatId(), callback.messageId()), () -> barcodeFlow.onCallback(callback, user));
    }

    /** The user behind the Telegram account; the Telegram language only sets the language of a new user. */
    private UserInfo resolve(long telegramUserId, String languageCode) {
        return food.resolveIdentity("telegram", String.valueOf(telegramUserId), supportedLanguage(languageCode));
    }

    /**
     * Maps a Telegram {@code language_code} to a bot language: "es-ES" gives es; null or a language the
     * bot does not speak (anything but ru, es, en) gives ru, the default.
     */
    static String supportedLanguage(String languageCode) {
        if (languageCode == null) {
            return DEFAULT_LANGUAGE;
        }
        String base = languageCode.toLowerCase(Locale.ROOT).split("[-_]")[0];
        return LANGUAGES.contains(base) ? base : DEFAULT_LANGUAGE;
    }

    /**
     * Classifies a non-command message into the request to publish: a photo is scanned for a barcode
     * (found: {@code barcode}, caption as the rest; otherwise {@code photo}); text with a valid barcode
     * is {@code barcode}; anything else is {@code text}. Text, a photo, or a barcode in either. A barcode is checked in the gateway (GS1 check digit, ZXing
     * on photos); what is next to it (a quantity, other words) travels along as text.
     */
    private MealRequest classify(Ctx ctx, IncomingUpdate.Message message) {
        UserInfo user = ctx.user();
        IncomingUpdate.Photo photo = message.largestPhoto();
        if (photo != null) {
            Optional<String> barcode = readBarcode(photo.fileId());
            if (barcode.isPresent()) {
                return requests.barcode(user, ctx.chatId(), ctx.messageId(), barcode.get(), message.caption());
            }
            return requests.photo(user, ctx.chatId(), ctx.messageId(), photo.fileId(), message.caption());
        }
        String text = message.text() == null ? "" : message.text();
        Optional<BarcodeDetector.Found> found = BarcodeDetector.find(text);
        if (found.isPresent()) {
            return requests.barcode(user, ctx.chatId(), ctx.messageId(), found.get().barcode(), found.get().rest());
        }
        return requests.text(user, ctx.chatId(), ctx.messageId(), text);
    }

    /** A photo Telegram will not hand over is simply treated as a food photo: Claude can still look at it. */
    private Optional<String> readBarcode(String fileId) {
        try {
            return telegram.downloadFile(fileId).flatMap(barcodeReader::read);
        } catch (TelegramUnavailableException | TelegramRejectedException e) {
            log.warn("Could not download the photo to look for a barcode: {}", e.getMessage());
            return Optional.empty();
        }
    }

    private void typing(long chatId) {
        try {
            telegram.sendChatAction(chatId, "typing");
        } catch (RuntimeException e) {
            log.debug("sendChatAction failed: {}", e.getMessage());
        }
    }

    /**
     * Failures of what we call are answered to the user; a failed publish is thrown for Telegram to retry.
     */
    private void guard(Ctx ctx, Runnable action) {
        try {
            action.run();
        } catch (PublishFailedException e) {
            throw e;
        } catch (FoodServiceUnavailableException e) {
            apologize(ctx.chatId(), ctx.messageId(), ctx.lang(), "unavailable", e);
        } catch (FoodServiceRejectedException e) {
            apologize(ctx.chatId(), ctx.messageId(), ctx.lang(), "generic.error", e);
        } catch (TelegramUnavailableException | TelegramRejectedException e) {
            log.warn("Telegram call failed while handling an update: {}", e.getMessage());
        } catch (RuntimeException e) {
            apologize(ctx.chatId(), ctx.messageId(), ctx.lang(), "generic.error", e);
        }
    }

    private void apologize(long chatId, long messageId, String language, String key, Exception cause) {
        log.warn("Answering with '{}' after: {}", key, cause.getMessage());
        try {
            telegram.sendMessage(OutgoingMessage.text(chatId,
                    messages.get(supportedLanguage(language), key), messageId));
        } catch (RuntimeException e) {
            log.warn("Could not even send the apology: {}", e.getMessage());
        }
    }
}
