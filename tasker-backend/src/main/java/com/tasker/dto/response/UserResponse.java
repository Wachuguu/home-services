package com.tasker.dto.response;

import com.tasker.model.User;
import com.tasker.model.UserRole;

import java.math.BigDecimal;
import java.util.UUID;

public record UserResponse(
        UUID id,
        String email,
        String fullName,
        String phoneNumber,
        boolean phoneVerified,
        UserRole role,
        Double latitude,
        Double longitude,
        String address,
        Boolean isAvailable,
        BigDecimal rating,
        Integer totalReviews
) {
    public static UserResponse fromEntity(User user) {
        Double lat = user.getLocation() != null ? user.getLocation().getY() : null;
        Double lng = user.getLocation() != null ? user.getLocation().getX() : null;

        return new UserResponse(
                user.getId(),
                user.getEmail(),
                user.getFullName(),
                user.getPhoneNumber(),
                user.getPhoneVerifiedAt() != null,
                user.getRole(),
                lat,
                lng,
                user.getAddress(),
                user.getIsAvailable(),
                user.getRating(),
                user.getTotalReviews()
        );
    }
}
