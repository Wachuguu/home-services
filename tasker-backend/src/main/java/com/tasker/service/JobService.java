package com.tasker.service;

import com.tasker.catalogue.Catalogue;
import com.tasker.job.JobAccess;
import com.tasker.job.JobAction;
import com.tasker.security.UserPrincipal;
import com.tasker.model.UserRole;
import com.tasker.model.UserStatus;
import com.tasker.exception.ApiException;
import org.springframework.http.HttpStatus;
import java.time.Clock;
import com.tasker.dto.request.CreateJobRequest;
import com.tasker.dto.response.JobResponse;
import com.tasker.exception.InvalidJobStateException;
import com.tasker.exception.ResourceNotFoundException;
import com.tasker.model.Job;
import com.tasker.model.JobStatus;
import com.tasker.model.ServiceCategory;
import com.tasker.model.User;
import com.tasker.repository.JobRepository;
import com.tasker.repository.ServiceCategoryRepository;
import com.tasker.repository.UserRepository;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.geom.PrecisionModel;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class JobService {

    private final JobRepository jobRepository;
    private final UserRepository userRepository;
    private final ServiceCategoryRepository serviceCategoryRepository;
    private final LocationService locationService;
    private final NotificationService notificationService;
    private final JobAccess jobAccess;
    private final Catalogue catalogue;
    private final Clock clock;
    private final GeometryFactory geometryFactory = new GeometryFactory(new PrecisionModel(), 4326);

    public JobService(JobRepository jobRepository, UserRepository userRepository,
                      ServiceCategoryRepository serviceCategoryRepository,
                      LocationService locationService, NotificationService notificationService,
                      JobAccess jobAccess, Catalogue catalogue, Clock clock) {
        this.catalogue = catalogue;
        this.jobRepository = jobRepository;
        this.userRepository = userRepository;
        this.serviceCategoryRepository = serviceCategoryRepository;
        this.locationService = locationService;
        this.notificationService = notificationService;
        this.jobAccess = jobAccess;
        this.clock = clock;
    }

    @Transactional
    public JobResponse createJob(UUID clientId, CreateJobRequest request) {
        User client = userRepository.findById(clientId)
                .orElseThrow(() -> new ResourceNotFoundException("User", "id", clientId));
        if (client.getPhoneVerifiedAt() == null) {
            throw new ApiException(HttpStatus.CONFLICT, "PHONE_NOT_VERIFIED",
                    "Confirm your phone number first. We send you a code by SMS, only this once.");
        }
        ServiceCategory category = serviceCategoryRepository.findByIdAndVisibleTrue(request.categoryId())
                .orElseThrow(() -> new ResourceNotFoundException("ServiceCategory", "id", request.categoryId()));

        catalogue.requireServed(request.latitude(), request.longitude());
        Point location = geometryFactory.createPoint(new Coordinate(request.longitude(), request.latitude()));

        Job job = Job.builder()
                .client(client)
                .category(category)
                .title(request.title())
                .description(request.description())
                .status(JobStatus.REQUESTED)
                .location(location)
                .address(request.address())
                .scheduledAt(request.scheduledAt())
                .estimatedCost(request.estimatedCost())
                .build();

        job = jobRepository.save(job);
        return JobResponse.fromEntity(job);
    }

    @Transactional(readOnly = true)
    public JobResponse getJob(UUID jobId, UserPrincipal person) {
        Job job = jobAccess.open(jobId, person, JobAction.VIEW);
        return JobResponse.fromEntity(job);
    }

    public List<JobResponse> getJobsByClient(UUID clientId) {
        return jobRepository.findByClientIdOrderByCreatedAtDesc(clientId).stream()
                .map(JobResponse::fromEntity).collect(Collectors.toList());
    }

    public List<JobResponse> getJobsByProvider(UUID providerId) {
        return jobRepository.findByProviderIdOrderByCreatedAtDesc(providerId).stream()
                .map(JobResponse::fromEntity).collect(Collectors.toList());
    }

    @Transactional
    public JobResponse matchProvider(UUID jobId, UserPrincipal person, UUID providerId) {
        Job job = jobAccess.open(jobId, person, JobAction.CHOOSE_PROVIDER);
        
        if (job.getStatus() != JobStatus.REQUESTED) {
            throw new InvalidJobStateException("Job must be in REQUESTED state to match a provider");
        }

        User provider = userRepository.findById(providerId)
                .filter(user -> user.getRole() == UserRole.PROVIDER && user.getStatus() == UserStatus.ACTIVE
                        && user.getPhoneVerifiedAt() != null && user.getApprovedAt() != null)
                .orElseThrow(() -> new ResourceNotFoundException("User", "id", providerId));

        job.setProvider(provider);
        job.setStatus(JobStatus.MATCHED);
        job = jobRepository.save(job);

        notificationService.sendNotification(providerId, "New Job Match", "You have been matched to a new job.", Map.of("jobId", jobId.toString()));

        return JobResponse.fromEntity(job);
    }

    @Transactional
    public JobResponse startJob(UUID jobId, UserPrincipal person) {
        Job job = jobAccess.open(jobId, person, JobAction.START);

        if (job.getStatus() != JobStatus.MATCHED) {
            throw new InvalidJobStateException("Job must be in MATCHED state to start");
        }

        job.setStatus(JobStatus.IN_PROGRESS);
        job.setStartedAt(clock.instant());
        job = jobRepository.save(job);

        return JobResponse.fromEntity(job);
    }

    @Transactional
    public JobResponse completeJob(UUID jobId, UserPrincipal person) {
        Job job = jobAccess.open(jobId, person, JobAction.FINISH);

        if (job.getStatus() != JobStatus.IN_PROGRESS) {
            throw new InvalidJobStateException("Job must be in IN_PROGRESS state to complete");
        }

        job.setStatus(JobStatus.COMPLETED);
        job.setCompletedAt(clock.instant());
        job = jobRepository.save(job);

        return JobResponse.fromEntity(job);
    }

    @Transactional
    public JobResponse cancelJob(UUID jobId, UserPrincipal person) {
        Job job = jobAccess.open(jobId, person, JobAction.CANCEL);

        if (job.getStatus() == JobStatus.COMPLETED || job.getStatus() == JobStatus.CANCELLED) {
            throw new InvalidJobStateException("Job cannot be cancelled in its current state");
        }

        job.setStatus(JobStatus.CANCELLED);
        job = jobRepository.save(job);

        return JobResponse.fromEntity(job);
    }
}
