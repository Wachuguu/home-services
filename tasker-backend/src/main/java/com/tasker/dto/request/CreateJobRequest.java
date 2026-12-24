package com.tasker.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.Instant;

public record CreateJobRequest(
        @NotNull Integer categoryId,
        @NotBlank String title,
        String description,
        @NotNull Double latitude,
        @NotNull Double longitude,
        String address,
        Instant scheduledAt,
        BigDecimal estimatedCost
) {}
