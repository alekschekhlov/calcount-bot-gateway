package org.calcount.gateway.food;

/** food-service did not answer (down, timeout, 5xx, 409 in progress, 429). */
public class FoodServiceUnavailableException extends RuntimeException {

    public FoodServiceUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
