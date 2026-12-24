package com.tasker.security;

import com.tasker.model.UserRole;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.UUID;

/** Who is asking, and from which login. */
@Getter
@AllArgsConstructor
public class UserPrincipal {
    private final UUID id;
    private final UserRole role;
    private final UUID sessionId;
}
