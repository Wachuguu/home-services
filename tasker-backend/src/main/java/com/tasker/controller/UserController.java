package com.tasker.controller;

import com.tasker.dto.request.UpdateLocationRequest;
import com.tasker.dto.response.UserResponse;
import com.tasker.security.UserPrincipal;
import com.tasker.service.UserService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** The logged-in person's own profile, home location and push address. */
@RestController
@RequestMapping("/api/v1/me")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping
    public ResponseEntity<UserResponse> getCurrentUser(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(userService.getUserById(principal.getId()));
    }

    @PutMapping("/location")
    public ResponseEntity<UserResponse> updateLocation(@AuthenticationPrincipal UserPrincipal principal,
                                                       @RequestBody @Valid UpdateLocationRequest request) {
        return ResponseEntity.ok(userService.updateLocation(principal.getId(), request));
    }

    @PutMapping("/fcm-token")
    public ResponseEntity<Void> updateFcmToken(@AuthenticationPrincipal UserPrincipal principal,
                                               @RequestBody Map<String, String> body) {
        userService.updateFcmToken(principal.getId(), body.get("fcmToken"));
        return ResponseEntity.ok().build();
    }
}
