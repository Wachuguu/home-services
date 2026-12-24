package com.tasker.payment;

/**
 * What the payment company told us. An error is never a success:
 * if we cannot be sure whether the request arrived, the answer is {@link Unknown}.
 */
public sealed interface GatewayResult {

    /** Received. This does not mean anyone has paid yet. */
    record Accepted(String reference) implements GatewayResult {}

    /** Certainly not done. It is safe to try again. */
    record Rejected(String reason) implements GatewayResult {}

    /** It may or may not have happened. Never try again before checking. */
    record Unknown(String reason) implements GatewayResult {}
}
