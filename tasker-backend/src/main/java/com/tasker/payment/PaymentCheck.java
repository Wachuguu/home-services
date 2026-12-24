package com.tasker.payment;

/** M-Pesa's answer to our own question "was this paid?". Only {@link Paid} confirms a payment. */
public sealed interface PaymentCheck {

    record Paid() implements PaymentCheck {}

    /** Certainly not paid. {@code code} is M-Pesa's reason. */
    record Failed(String code) implements PaymentCheck {}

    /** Still busy, not reachable, or an answer we do not know. Ask again later. */
    record NotClear() implements PaymentCheck {}
}
