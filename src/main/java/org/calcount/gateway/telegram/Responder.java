package org.calcount.gateway.telegram;

import org.calcount.gateway.render.Messages;
import org.springframework.stereotype.Component;

/** Sends a localized reply to the message being answered. */
@Component
public class Responder {

    private final TelegramClient telegram;
    private final Messages messages;

    Responder(TelegramClient telegram, Messages messages) {
        this.telegram = telegram;
        this.messages = messages;
    }

    /** Replies with the message {@code key} in the user's language. */
    public void reply(Ctx ctx, String key, Object... args) {
        replyText(ctx, messages.get(ctx.lang(), key, args));
    }

    /** Replies with ready text, clipped to Telegram's limit. */
    public void replyText(Ctx ctx, String text) {
        telegram.sendMessage(OutgoingMessage.text(ctx.chatId(), clip(text), ctx.messageId()));
    }

    /** Telegram refuses messages over 4096 characters: longer text is cut with a trailing ellipsis. */
    static String clip(String text) {
        return text.length() <= 4000 ? text : text.substring(0, 3990) + "\n…";
    }
}
