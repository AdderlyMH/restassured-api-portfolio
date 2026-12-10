package org.example.orders.error;

/** A semantically invalid request that Bean Validation alone cannot detect (maps to 400). */
public class InvalidRequestException extends RuntimeException {

    public InvalidRequestException(String message) {
        super(message);
    }
}
