package org.calcount.gateway.telegram;

/** Telegram refused the call (the user blocked the bot, a message was deleted...): retrying cannot help. */
public class TelegramRejectedException extends RuntimeException {

    public TelegramRejectedException(String message, Throwable cause) {
        super(message, cause);
    }
}
