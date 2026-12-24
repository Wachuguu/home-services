package com.tasker.model;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Entity
@Table(name = "services")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ServiceCategory {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    private String name;
    private String description;
    private String iconName;

    @Enumerated(EnumType.STRING)
    private com.tasker.catalogue.Catalogue.PricingType pricingType;

    /** Clients can only see and book visible services. */
    private boolean visible;
    private Instant createdAt;
}
