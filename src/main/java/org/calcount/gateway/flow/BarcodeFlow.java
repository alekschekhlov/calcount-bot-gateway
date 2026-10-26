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
 * Pick the product, then the weight. No dialogue state is stored, so any replica can continue the
 * dialogue: the state lives in the buttons ({@code callback_data}) and in the text of the bot's own
 * messages (the last line of the weight prompt is {@code Product #<food_id>}, which a typed reply
 * recovers from the replied-to message).
 *
 * <pre>
 *   bp:&lt;food_id&gt;              pick a product      -> ask for the weight
 *   bw:&lt;food_id&gt;:&lt;grams&gt;     pick a weight       -> publish kind log_food
 *   ba:&lt;barcode&gt;              not this product    -> ask for a photo of the label
 * </pre>
 *
 * <p>Telegram caps {@code callback_data} at 64 bytes; every format above fits (ids are longs, a barcode
 * has at most 14 digits), and {@link Keyboard.Button} rejects anything longer where the buttons are
 * built. For a callback and for a typed weight {@code request_id} is derived from the message the user
 * acted on (the one with the buttons, or the typed reply), so a double tap logs one entry.
 */
@Component
public class BarcodeFlow {

    private static final Logger log = LoggerFactory.getLogger(BarcodeFlow.class);
    private static final Pattern PRODUCT_MARKER = Pattern.compile("(?:Product|Producto|Продукт) #(\\d+)");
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

    /**
     * Handles a tap on an inline button. Data that is not one of the formats above (unknown prefix,
     * missing or non-numeric part) is logged and the tap is acknowledged without effect, so the button
     * stops spinning on the user's client.
     *
     * @param callback the tap; {@code data} is the {@code callback_data} of the button
     * @param user     the resolved user
     * @throws org.calcount.gateway.kafka.PublishFailedException if a weight tap could not be published
     */
    public void onCallback(IncomingUpdate.Callback callback, UserInfo user) {
        Ctx ctx = new Ctx(user, callback.chatId(), callback.messageId());
        String[] parts = callback.data().split(":");
        try {
            switch (parts[0]) {
                case "bp" -> pick(callback, ctx, Long.parseLong(parts[1]));
                case "bo" -> otherWeight(callback, ctx, Long.parseLong(parts[1]));
                case "bw" -> weight(callback, ctx, Long.parseLong(parts[1]), new BigDecimal(parts[2]));
                case "ba" -> addProduct(callback, ctx, parts[1]);
                default -> telegram.answerCallbackQuery(callback.id(), null);
            }
        } catch (NumberFormatException | ArrayIndexOutOfBoundsException e) {
            log.warn("Ignored a callback with unreadable data: {}", callback.data());
            telegram.answerCallbackQuery(callback.id(), null);
        }
    }

    /**
     * {@code bp:<food_id>}: a product was picked. Edits the message into the weight prompt with a button
     * for one serving (only if the product has a serving size), for 100 g and for "Other weight". If the product is gone or
     * not visible to the user the message says so.
     */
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
        String name = displayName(product);
        telegram.editMessageText(ctx.chatId(), ctx.messageId(),
                messages.get(ctx.lang(), "weight.prompt", name, foodId),
                new Keyboard(List.of(buttons,
                        List.of(new Keyboard.Button(messages.get(ctx.lang(), "weight.other"), "bo:" + foodId)))));
    }

    private static String displayName(Food product) {
        return product.brand() == null ? product.name() : product.name() + " (" + product.brand() + ")";
    }

    /**
     * {@code bo:<food_id>}: "Other weight". An edited message cannot carry a ForceReply, so a new message is
     * sent that makes the client open the input as a reply; it carries the {@code Product #<food_id>} marker
     * that {@link #onReply} reads back.
     */
    private void otherWeight(IncomingUpdate.Callback callback, Ctx ctx, long foodId) {
        telegram.answerCallbackQuery(callback.id(), null);
        var found = food.food(foodId, ctx.user().id(), ctx.lang());
        if (found.isEmpty()) {
            telegram.editMessageText(ctx.chatId(), ctx.messageId(), messages.get(ctx.lang(), "weight.gone"), null);
            return;
        }
        telegram.sendMessage(OutgoingMessage.forceReply(ctx.chatId(),
                messages.get(ctx.lang(), "weight.ask", displayName(found.get()), foodId), ctx.messageId()));
    }

    /**
     * {@code bw:<food_id>:<grams>}: a weight was picked. Publishes {@code kind: log_food}; the message
     * with the buttons is the request, so a double tap is one entry. Nothing is computed here: the
     * worker computes the nutrients and logs the entry.
     */
    private void weight(IncomingUpdate.Callback callback, Ctx ctx, long foodId, BigDecimal grams) {
        telegram.answerCallbackQuery(callback.id(), null);
        publisher.publish(requests.logFood(ctx.user(), ctx.chatId(), ctx.messageId(), foodId, grams));
        telegram.editMessageText(ctx.chatId(), ctx.messageId(),
                messages.get(ctx.lang(), "weight.chosen", Fmt.grams(grams)), null);
    }

    /**
     * {@code ba:<barcode>}: "Not this product". Sends a ForceReply prompt for a photo of the nutrition
     * table, marked {@code [override]} so the reply is published with {@code override: true} (the reading
     * becomes the user's personal copy). Answers "not available" while {@code gateway.label-photos-enabled}
     * is off or the barcode is not valid.
     */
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
     * A reply to one of the bot's messages. A text reply to a weight prompt ({@code Product #<food_id>})
     * is read as grams and published as {@code kind: log_food}; text that is not a weight gets
     * "Send the weight in grams". A photo reply to a label prompt is published as {@code label_photo}
     * (only while label photos are enabled).
     *
     * @param ctx     who wrote, where, and the id of the reply (the {@code request_id} source)
     * @param message the incoming message
     * @return true when it answered one of the prompts and has been handled; false when it is an
     *         ordinary message that the caller must classify
     * @throws org.calcount.gateway.kafka.PublishFailedException if the request could not be published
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
