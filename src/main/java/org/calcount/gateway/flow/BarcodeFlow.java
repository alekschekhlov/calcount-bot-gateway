package org.calcount.gateway.flow;

import java.math.BigDecimal;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.calcount.gateway.GatewayProperties;
import org.calcount.gateway.barcode.BarcodeDetector;
import org.calcount.gateway.barcode.WeightText;
import org.calcount.gateway.food.Dtos.Food;
import org.calcount.gateway.food.Dtos.UserInfo;
import org.calcount.gateway.food.FoodServiceClient;
import org.calcount.gateway.kafka.RequestPublisher;
import org.calcount.gateway.render.Fmt;
import org.calcount.gateway.render.Messages;
import org.calcount.gateway.telegram.Ctx;
import org.calcount.gateway.telegram.IncomingUpdate;
import org.calcount.gateway.telegram.Keyboard;
import org.calcount.gateway.telegram.OutgoingMessage;
import org.calcount.gateway.telegram.Responder;
import org.calcount.gateway.telegram.TelegramClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Pick the product, then the weight. No dialogue state is stored: it lives in the buttons
 * (callback_data) and in the text of the bot's own messages ("Product #77").
 *
 * <pre>
 *   bp:&lt;food_id&gt;              pick a product      -> ask for the weight
 *   bw:&lt;food_id&gt;:&lt;grams&gt;     pick a weight       -> publish kind log_food
 *   ba:&lt;barcode&gt;              not this product    -> ask for a photo of the label
 * </pre>
 */
@Component
public class BarcodeFlow {

    private static final Logger log = LoggerFactory.getLogger(BarcodeFlow.class);
    private static final Pattern PRODUCT_MARKER = Pattern.compile("Product #(\\d+)");
    private static final String OVERRIDE_MARKER = "[override]";
    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private final FoodServiceClient food;
    private final TelegramClient telegram;
    private final RequestPublisher publisher;
    private final RequestFactory requests;
    private final Responder responder;
    private final Messages messages;
    private final GatewayProperties properties;

    BarcodeFlow(FoodServiceClient food, TelegramClient telegram, RequestPublisher publisher, RequestFactory requests,
            Responder responder, Messages messages, GatewayProperties properties) {
        this.food = food;
        this.telegram = telegram;
        this.publisher = publisher;
        this.requests = requests;
        this.responder = responder;
        this.messages = messages;
        this.properties = properties;
    }

    public void onCallback(IncomingUpdate.Callback callback, UserInfo user) {
        Ctx ctx = new Ctx(user, callback.chatId(), callback.messageId());
        String[] parts = callback.data().split(":");
        try {
            switch (parts[0]) {
                case "bp" -> pick(callback, ctx, Long.parseLong(parts[1]));
                case "bw" -> weight(callback, ctx, Long.parseLong(parts[1]), new BigDecimal(parts[2]));
                case "ba" -> addProduct(callback, ctx, parts[1]);
                default -> telegram.answerCallbackQuery(callback.id(), null);
            }
        } catch (NumberFormatException | ArrayIndexOutOfBoundsException e) {
            log.warn("Ignored a callback with unreadable data: {}", callback.data());
            telegram.answerCallbackQuery(callback.id(), null);
        }
    }

    /** A product was picked: ask how much. */
    private void pick(IncomingUpdate.Callback callback, Ctx ctx, long foodId) {
        telegram.answerCallbackQuery(callback.id(), null);
        var found = food.food(foodId, ctx.user().id(), ctx.lang());
        if (found.isEmpty()) {
            telegram.editMessageText(ctx.chatId(), ctx.messageId(), messages.get(ctx.lang(), "weight.gone"), null);
            return;
        }
        Food product = found.get();
        List<Keyboard.Button> buttons = new java.util.ArrayList<>();
        if (product.servingG() != null) {
            buttons.add(new Keyboard.Button(messages.get(ctx.lang(), "weight.serving", Fmt.grams(product.servingG())),
                    "bw:" + foodId + ":" + product.servingG().stripTrailingZeros().toPlainString()));
        }
        buttons.add(new Keyboard.Button(messages.get(ctx.lang(), "weight.hundred"), "bw:" + foodId + ":100"));
        String name = product.brand() == null ? product.name() : product.name() + " (" + product.brand() + ")";
        telegram.editMessageText(ctx.chatId(), ctx.messageId(),
                messages.get(ctx.lang(), "weight.prompt", name, foodId), new Keyboard(List.of(buttons)));
    }

    /** A weight was picked: log it. The message with the buttons is the request, so a double tap is one entry. */
    private void weight(IncomingUpdate.Callback callback, Ctx ctx, long foodId, BigDecimal grams) {
        telegram.answerCallbackQuery(callback.id(), null);
        publisher.publish(requests.logFood(ctx.user(), ctx.chatId(), ctx.messageId(), foodId, grams));
        telegram.editMessageText(ctx.chatId(), ctx.messageId(),
                messages.get(ctx.lang(), "weight.chosen", Fmt.grams(grams)), null);
    }

    /** "Not this product": ask for a photo of the nutrition table (a personal copy of the barcode). */
    private void addProduct(IncomingUpdate.Callback callback, Ctx ctx, String barcode) {
        if (!properties.labelPhotosEnabled() || !BarcodeDetector.isValid(barcode)) {
            telegram.answerCallbackQuery(callback.id(), messages.get(ctx.lang(), "label.disabled"));
            return;
        }
        telegram.answerCallbackQuery(callback.id(), null);
        telegram.sendMessage(OutgoingMessage.forceReply(ctx.chatId(),
                messages.get(ctx.lang(), "label.prompt", barcode) + "\n" + OVERRIDE_MARKER, ctx.messageId()));
    }

    /**
     * A reply to one of the bot's messages. Returns true when it was an answer to the weight prompt (or a
     * label photo) and has been handled; false when it is an ordinary message.
     */
    public boolean onReply(Ctx ctx, IncomingUpdate.Message message) {
        IncomingUpdate.ReplyTo replyTo = message.replyTo();
        if (replyTo == null || !replyTo.fromBot()) {
            return false;
        }
        Matcher product = PRODUCT_MARKER.matcher(replyTo.text());
        if (product.find() && message.text() != null) {
            BigDecimal grams = WeightText.parse(message.text());
            if (grams == null) {
                responder.reply(ctx, "weight.invalid");
            } else {
                publisher.publish(requests.logFood(ctx.user(), ctx.chatId(), ctx.messageId(),
                        Long.parseLong(product.group(1)), grams));
            }
            return true;
        }
        if (properties.labelPhotosEnabled() && message.largestPhoto() != null) {
            var barcode = BarcodeDetector.find(replyTo.text());
            if (barcode.isPresent()) {
                publisher.publish(requests.labelPhoto(ctx.user(), ctx.chatId(), ctx.messageId(),
                        barcode.get().barcode(), message.largestPhoto().fileId(),
                        replyTo.text().contains(OVERRIDE_MARKER)));
                return true;
            }
        }
        return false;
    }
}
