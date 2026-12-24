package com.tasker.dto.request;

import jakarta.validation.constraints.NotNull;

/** Where a provider works from. Used for the rough distance that clients see. */
public record UpdateLocationRequest(
        @NotNull Double latitude,
        @NotNull Double longitude,
        String address
) {}
