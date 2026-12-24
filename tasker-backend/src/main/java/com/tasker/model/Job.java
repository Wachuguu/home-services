package com.tasker.model;

import com.tasker.catalogue.Catalogue.PricingType;
import jakarta.persistence.*;
import lombok.*;
import org.locationtech.jts.geom.Point;

import java.time.Instant;
import java.util.UUID;

/** Load it through JobAccess only, and change its status only with JobAccess.move. */
@Entity
@Table(name = "jobs")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Job {
    @Id
    @GeneratedValue
    private UUID id;

    @ManyToOne
    @JoinColumn(name = "client_id")
    private User client;

    /** Empty until a provider accepts. */
    @ManyToOne
    @JoinColumn(name = "provider_id")
    private User provider;

    @ManyToOne
    @JoinColumn(name = "category_id")
    private ServiceCategory service;

    @Enumerated(EnumType.STRING)
    private PricingType pricingType;
    private Integer sizeId;
    private Integer hours;

    @Enumerated(EnumType.STRING)
    private JobStatus status;

    private Instant startsAt;
    private String description;

    /** Empty when the client's phone gave no location. */
    @Column(columnDefinition = "geography(Point, 4326)")
    private Point location;
    private int areaId;
    private String estate;
    private String landmark;

    // Saved when a provider is chosen.
    private Integer unitPriceKes;
    private Integer priceKes;
    private Integer commissionPercent;
    private Integer lateCancelKes;
    private Integer lateCancelPercent;

    /** Quote jobs: the whole labour price with extras, once it is paid. {@link #priceKes} stays the call-out fee. */
    private Integer labourKes;
    private Instant finishedAt;
    /** Only the visit happened, so the provider can get the call-out fee at most. */
    private boolean visitOnly;
    /** Without an answer from the client, the provider is paid at this time, unless something stops it. */
    private Instant confirmBy;
    /** After finishing: how often the client was asked to confirm. */
    private int remindersSent;

    /** Set by an admin: no money of this job moves until it is empty again. */
    private Instant frozenAt;
    private Instant payBy;
    private Instant lastActivityAt;
    private Instant createdAt;
    private Instant updatedAt;
}
