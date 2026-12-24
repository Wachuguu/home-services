package com.tasker.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/** Which job to pay, and from which phone. There is no amount on purpose: the server knows the agreed price. */
public record InitiatePaymentRequest(
        @NotNull UUID jobId,
        @NotBlank String phoneNumber
) {}
