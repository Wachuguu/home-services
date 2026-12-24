package com.tasker.exception;

/** M-Pesa did not take the request, so no payment started. Becomes 503. */
public class PaymentException extends RuntimeException {
    public PaymentException(String message) {
        super(message);
    }
}
