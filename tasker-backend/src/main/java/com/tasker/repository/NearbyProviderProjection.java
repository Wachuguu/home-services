package com.tasker.repository;

import java.math.BigDecimal;
import java.util.UUID;

public interface NearbyProviderProjection {
    UUID getProviderId();
    String getFullName();
    Double getDistanceMeters();
    BigDecimal getRating();
    Integer getTotalReviews();
    Integer getPriceKes();
    String getProfileImageUrl();
}
