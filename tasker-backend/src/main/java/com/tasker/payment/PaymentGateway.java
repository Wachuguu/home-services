package com.tasker.payment;

/**
 * The only way money requests leave the server. {@code token} is a new secret for each request:
 * M-Pesa sends its answer to an address that contains it, so nobody else can invent one.
 */
public interface PaymentGateway {

    /** Asks the client's phone for the M-Pesa PIN. */
    GatewayResult requestPayment(String phoneNumber, int amountKes, String reference, String token);

    /** Asks M-Pesa what happened to a payment request. */
    PaymentCheck checkPayment(String checkoutId);

    /** Sends money to a phone. {@code ourId} is saved before sending, so M-Pesa can be asked about it later. */
    GatewayResult payOut(String phoneNumber, int amountKes, String ourId, String token);

    /** Gives a whole payment back to the phone that paid. */
    GatewayResult reverse(String receipt, int amountKes, String token);

    /** Asks about money we sent. The answer arrives later, as a message with this token. */
    GatewayResult askAboutTransfer(String id, String token);
}
