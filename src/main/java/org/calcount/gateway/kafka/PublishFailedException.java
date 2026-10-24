package org.calcount.gateway.kafka;

/** The broker did not acknowledge a request: the webhook answers 500 so Telegram delivers the update again. */
public class PublishFailedException extends RuntimeException {

    public PublishFailedException(String message, Throwable cause) {
        super(message, cause);
    }
}
