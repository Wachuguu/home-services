package com.tasker.dto.response;

import com.tasker.model.Payment;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** A payment as the client and admin see it. PENDING means "waiting for M-Pesa", never "paid". */
public record PaymentResponse(
        UUID id,
        UUID jobId,
        BigDecimal amount,
        String status,
        String mpesaReceiptNumber,
        Instant createdAt
) {
    public static PaymentResponse fromEntity(Payment payment) {
        return new PaymentResponse(
                payment.getId(),
                payment.getJob().getId(),
                payment.getAmount(),
                payment.getStatus().name(),
                payment.getMpesaReceiptNumber(),
                payment.getCreatedAt()
        );
    }
}
