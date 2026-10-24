package org.calcount.gateway.food;

/** food-service refused the request: 400/422 (bad value) or 404 (not found). */
public class FoodServiceRejectedException extends RuntimeException {

    private final int status;

    public FoodServiceRejectedException(int status, String message, Throwable cause) {
        super(message, cause);
        this.status = status;
    }

    public int status() {
        return status;
    }

    public boolean isNotFound() {
        return status == 404;
    }
}
