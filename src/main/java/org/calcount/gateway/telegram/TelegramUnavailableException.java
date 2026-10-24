package org.calcount.gateway.telegram;

/** Telegram could not be reached or asked us to slow down (429, 5xx): worth retrying. */
public class TelegramUnavailableException extends RuntimeException {

    public TelegramUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
