package org.calcount.gateway.telegram;

import java.util.List;

/** The parts of a Telegram Update the bot uses. Anything else is ignored. */
public record IncomingUpdate(long updateId, Message message, Callback callback) {

    public record Photo(String fileId, long fileSize) {}

    /** A message the bot was sent. replyTo is the message this one answers, if any. */
    public record Message(long messageId, long chatId, long fromId, String languageCode, String text,
            String caption, List<Photo> photos, ReplyTo replyTo) {

        /** The largest photo (Telegram lists the sizes of one photo from small to large). */
        public Photo largestPhoto() {
            return photos.isEmpty() ? null : photos.get(photos.size() - 1);
        }
    }

    public record ReplyTo(long messageId, boolean fromBot, String text) {}

    /** A tap on an inline button; messageId is the message that holds the button. */
    public record Callback(String id, long fromId, String languageCode, long chatId, long messageId, String data) {}
}
