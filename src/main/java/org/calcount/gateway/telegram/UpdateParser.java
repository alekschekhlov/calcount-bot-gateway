package org.calcount.gateway.telegram;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import tools.jackson.databind.JsonNode;

/** Reads the fields the bot needs from a raw Update; private chats only, bots ignored. */
public final class UpdateParser {

    private UpdateParser() {}

    /**
     * @param update the raw Update, may be null
     * @return the message or button tap, or empty for anything else: a missing {@code update_id}, another
     *         update type, a chat that is not private, a sender that is a bot, or a button without data
     */
    public static Optional<IncomingUpdate> parse(JsonNode update) {
        if (update == null || !update.has("update_id")) {
            return Optional.empty();
        }
        long updateId = update.path("update_id").asLong();
        JsonNode message = update.path("message");
        if (message.isObject()) {
            return message(message).map(m -> new IncomingUpdate(updateId, m, null));
        }
        JsonNode callback = update.path("callback_query");
        if (callback.isObject()) {
            return callback(callback).map(c -> new IncomingUpdate(updateId, null, c));
        }
        return Optional.empty();
    }

    private static Optional<IncomingUpdate.Message> message(JsonNode m) {
        if (!"private".equals(m.path("chat").path("type").asString("")) || m.path("from").path("is_bot").asBoolean()) {
            return Optional.empty();
        }
        List<IncomingUpdate.Photo> photos = new ArrayList<>();
        m.path("photo").forEach(p -> photos.add(
                new IncomingUpdate.Photo(p.path("file_id").asString(), p.path("file_size").asLong())));
        JsonNode reply = m.path("reply_to_message");
        IncomingUpdate.ReplyTo replyTo = reply.isObject() ? new IncomingUpdate.ReplyTo(
                reply.path("message_id").asLong(), reply.path("from").path("is_bot").asBoolean(),
                reply.path("text").asString("")) : null;
        return Optional.of(new IncomingUpdate.Message(m.path("message_id").asLong(), m.path("chat").path("id").asLong(),
                m.path("from").path("id").asLong(), blankToNull(m.path("from").path("language_code").asString("")),
                blankToNull(m.path("text").asString("")), blankToNull(m.path("caption").asString("")), photos, replyTo));
    }

    private static Optional<IncomingUpdate.Callback> callback(JsonNode c) {
        JsonNode message = c.path("message");
        if (!"private".equals(message.path("chat").path("type").asString("")) || c.path("from").path("is_bot").asBoolean()
                || !c.has("data")) {
            return Optional.empty();
        }
        return Optional.of(new IncomingUpdate.Callback(c.path("id").asString(), c.path("from").path("id").asLong(),
                blankToNull(c.path("from").path("language_code").asString("")), message.path("chat").path("id").asLong(),
                message.path("message_id").asLong(), c.path("data").asString()));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
