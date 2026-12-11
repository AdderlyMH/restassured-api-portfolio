package org.example.shipping;

/** orders-api answered with an unexpected status (or an unreadable body). */
public class OrdersApiException extends RuntimeException {

    private final int status;

    public OrdersApiException(int status, String message) {
        super(message);
        this.status = status;
    }

    public OrdersApiException(String message, Throwable cause) {
        super(message, cause);
        this.status = -1;
    }

    /** The HTTP status, or -1 if no response was read. */
    public int status() {
        return status;
    }
}
