package com.tasker.payment;

import java.math.BigDecimal;

/** The only way money requests leave the server. */
public interface PaymentGateway {

    /** Asks the client's phone for the M-Pesa PIN. */
    GatewayResult requestPayment(String phoneNumber, BigDecimal amount, String accountReference);

    /** Sends money to a phone. */
    GatewayResult payOut(String phoneNumber, BigDecimal amount, String remarks);
}
