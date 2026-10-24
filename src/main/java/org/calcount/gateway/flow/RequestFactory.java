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

/** Builds meals.requests.v1 messages. request_id comes from the message the user acted on. */
@Component
public class RequestFactory {

    static final String PROVIDER = "telegram";

    public MealRequest text(UserInfo user, long chatId, long messageId, String text) {
        return build(user, chatId, messageId, RequestKind.TEXT, text, null, null, false, null, null);
    }

    public MealRequest photo(UserInfo user, long chatId, long messageId, String photoRef, String caption) {
        return build(user, chatId, messageId, RequestKind.PHOTO, caption, null, photoRef, false, null, null);
    }

    /** rest is the quantity or other words next to the barcode, or null. */
    public MealRequest barcode(UserInfo user, long chatId, long messageId, String barcode, String rest) {
        return build(user, chatId, messageId, RequestKind.BARCODE, rest == null || rest.isBlank() ? null : rest,
                barcode, null, false, null, null);
    }

    /** The user picked a product and a weight. */
    public MealRequest logFood(UserInfo user, long chatId, long messageId, long foodId, BigDecimal grams) {
        return build(user, chatId, messageId, RequestKind.LOG_FOOD, null, null, null, false, foodId, grams);
    }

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
