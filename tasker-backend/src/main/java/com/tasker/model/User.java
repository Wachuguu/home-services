package com.tasker.model;

import jakarta.persistence.*;
import lombok.*;
import org.locationtech.jts.geom.Point;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** A client, provider or admin. Phone numbers are stored as +254..., one account per number. */
@Entity
@Table(name = "users")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@EntityListeners(AuditingEntityListener.class)
public class User {
    @Id
    @GeneratedValue
    private UUID id;

    private String email;
    private String passwordHash;
    private String fullName;
    private String phoneNumber;

    @Enumerated(EnumType.STRING)
    private UserRole role;

    private String profileImageUrl;

    @Column(columnDefinition = "geography(Point, 4326)")
    private Point location;

    private String address;

    @Builder.Default
    private Boolean isAvailable = true;

    @Builder.Default
    private BigDecimal rating = BigDecimal.ZERO;

    @Builder.Default
    private Integer totalReviews = 0;

    private String fcmToken;

    @Enumerated(EnumType.STRING)
    @Builder.Default
    private UserStatus status = UserStatus.ACTIVE;

    private Instant phoneVerifiedAt;
    private Instant approvedAt;
    private Instant passwordResetAt;

    /** Providers only: where the earnings go. Empty: {@link #phoneNumber}. */
    private String payoutPhone;
    private Instant payoutPhoneChangedAt;

    // Admins only. Changed with SQL in AccountService.
    @Column(insertable = false, updatable = false)
    private String authenticatorSecret;
    @Column(insertable = false, updatable = false)
    private long authenticatorLastStep;

    @CreatedDate
    private Instant createdAt;

    @LastModifiedDate
    private Instant updatedAt;
}
