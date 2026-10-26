package org.calcount.gateway.flow;

import java.math.BigDecimal;
import java.time.Instant;
import org.calcount.gateway.food.Dtos.UserInfo;
import org.calcount.messages.ClientRef;
import org.calcount.messages.MealRequest;
import org.calcount.messages.RequestIds;
import org.calcount.messages.RequestKind;
import org.calcount.messages.UserContext;
import org.springframework.stereotype.Component;

/**
 * Builds meals.requests.v1 messages (schema version 1). {@code request_id} is
 * {@code UUIDv5("telegram:{chat_id}:{message_id}")} of the message the user acted on, so a redelivered
 * update, or a double tap on a button, gives the same id and the worker deduplicates it. All methods
 * take the resolved user and the chat and message ids; the user's time zone, language and country are
 * copied into the request.
 */
@Component
public class RequestFactory {

    static final String PROVIDER = "telegram";

    /** {@code kind: text}: the food is named in words; {@code text} is the whole message. */
    public MealRequest text(UserInfo user, long chatId, long messageId, String text) {
        return build(user, chatId, messageId, RequestKind.TEXT, text, null, null, false, null, null);
    }

    /** {@code kind: photo}: a food photo for Claude; {@code photoRef} is the Telegram file id, {@code caption} may be null. */
    public MealRequest photo(UserInfo user, long chatId, long messageId, String photoRef, String caption) {
        return build(user, chatId, messageId, RequestKind.PHOTO, caption, null, photoRef, false, null, null);
    }

    /**
     * {@code kind: barcode}. {@code rest} is the quantity or other words next to the barcode (it becomes
     * {@code text}); null or blank means a barcode on its own, which the worker answers with a product
     * choice and never logs.
     */
    public MealRequest barcode(UserInfo user, long chatId, long messageId, String barcode, String rest) {
        return build(user, chatId, messageId, RequestKind.BARCODE, rest == null || rest.isBlank() ? null : rest,
                barcode, null, false, null, null);
    }

    /** {@code kind: log_food}: the user picked a product ({@code foodId}) and a weight in grams. */
    public MealRequest logFood(UserInfo user, long chatId, long messageId, long foodId, BigDecimal grams) {
        return build(user, chatId, messageId, RequestKind.LOG_FOOD, null, null, null, false, foodId, grams);
    }

    /**
     * {@code kind: label_photo}: a photo of a nutrition table for {@code barcode}; {@code override} makes
     * the reading the user's personal copy instead of a shared product.
     */
    public MealRequest labelPhoto(UserInfo user, long chatId, long messageId, String barcode, String photoRef,
            boolean override) {
        return build(user, chatId, messageId, RequestKind.LABEL_PHOTO, null, barcode, photoRef, override, null, null);
    }

    private static MealRequest build(UserInfo user, long chatId, long messageId, RequestKind kind, String text,
            String barcode, String photoRef, boolean override, Long foodId, BigDecimal grams) {
        String chat = String.valueOf(chatId);
        String message = String.valueOf(messageId);
        return new MealRequest(1, RequestIds.forMessage(PROVIDER, chat, message), Instant.now(),
                new UserContext(user.id(), user.timezone(), user.language(), user.country()),
                new ClientRef(PROVIDER, chat, message), kind, text, barcode, photoRef, override, foodId, grams);
    }
}
