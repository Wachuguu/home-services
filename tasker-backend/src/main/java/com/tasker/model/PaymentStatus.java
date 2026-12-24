package com.tasker.model;

/** PENDING waits for M-Pesa, HELD is paid and kept until the job is finished, RELEASED went to the provider. */
public enum PaymentStatus {
    PENDING, HELD, RELEASED, REFUNDED, FAILED
}
