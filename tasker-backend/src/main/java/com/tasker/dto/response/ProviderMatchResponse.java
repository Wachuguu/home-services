package com.tasker.dto.response;

import java.math.BigDecimal;
import java.util.UUID;

public record ProviderMatchResponse(
        UUID providerId,
        String fullName,
        Double distanceKm,
        BigDecimal rating,
        Integer totalReviews,
        Integer priceKes,
        String profileImageUrl
) {}
