package org.calcount.gateway.telegram;

/**
 * A text message; keyboard is optional, forceReply opens a reply to this message on the user's client.
 *
 * @param replyToMessageId message to reply to, or null
 */
public record OutgoingMessage(long chatId, String text, Long replyToMessageId, Keyboard keyboard, boolean forceReply) {

    public static OutgoingMessage text(long chatId, String text, Long replyTo) {
        return new OutgoingMessage(chatId, text, replyTo, null, false);
    }

    public static OutgoingMessage withKeyboard(long chatId, String text, Long replyTo, Keyboard keyboard) {
        return new OutgoingMessage(chatId, text, replyTo, keyboard, false);
    }

    public static OutgoingMessage forceReply(long chatId, String text, Long replyTo) {
        return new OutgoingMessage(chatId, text, replyTo, null, true);
    }
}
