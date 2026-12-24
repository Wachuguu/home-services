package com.tasker.visit;

import com.tasker.job.JobPhotos;
import com.tasker.job.JobViews.View;
import com.tasker.security.UserPrincipal;
import com.tasker.visit.Cancellations.Cost;
import com.tasker.visit.Places.Location;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;

/** The day of the visit. Who may do what is decided in JobAccess and JobRules, not here. */
@RestController
@RequestMapping("/api/v1")
public class VisitController {

    record SetOffBody(@Valid Location location) {}
    record ArriveBody(@NotNull(message = "Enter the 4 digits.") @Pattern(regexp = "\\d{4}", message = "Enter the 4 digits.") String code,
                      @Valid Location location, Boolean withoutLocation) {}
    record CancelBody(Integer shownRefund, Boolean providerAskedMe) {}
    record ReasonBody(@NotBlank(message = "Write a reason.") @Size(max = 500) String reason) {}

    private final Visits visits;
    private final Cancellations cancellations;
    private final JobPhotos photos;

    VisitController(Visits visits, Cancellations cancellations, JobPhotos photos) {
        this.cancellations = cancellations;
        this.visits = visits;
        this.photos = photos;
    }

    @GetMapping("/jobs/{id}/code")
    ResponseEntity<Map<String, String>> code(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal person) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("code", visits.code(id, person)));
    }

    @PostMapping("/jobs/{id}/set-off")
    View setOff(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal person, @RequestBody @Valid SetOffBody body) {
        return visits.setOff(id, person, body.location());
    }

    @PostMapping("/jobs/{id}/arrive")
    View arrive(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal person, @RequestBody @Valid ArriveBody body) {
        return visits.arrive(id, person, body.code(), body.location(), Boolean.TRUE.equals(body.withoutLocation()));
    }

    /** Only when the phone gave no location at the door. */
    @PostMapping("/jobs/{id}/work-area-photos")
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, UUID> workArea(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal person, @RequestParam MultipartFile file) throws IOException {
        return Map.of("id", photos.addWorkArea(id, person, file.getBytes()));
    }

    @GetMapping("/jobs/{id}/cancel-preview")
    Cost cancelPreview(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal person) {
        return cancellations.preview(id, person);
    }

    /** Before payment there is nothing to show, so then the body can be empty. */
    @PostMapping("/jobs/{id}/cancel")
    View cancel(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal person, @RequestBody(required = false) CancelBody body) {
        return cancellations.cancel(id, person, body == null ? null : body.shownRefund(), body != null && Boolean.TRUE.equals(body.providerAskedMe()));
    }

    @PostMapping("/jobs/{id}/no-show")
    View noShow(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal person) {
        return cancellations.noShow(id, person);
    }

    // ---- admins (see SecurityConfig)

    @PostMapping("/admin/jobs/{id}/arrive")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void start(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal admin, @RequestBody @Valid ReasonBody body) {
        visits.startByAdmin(id, admin, body.reason());
    }

    @PostMapping("/admin/jobs/{id}/code/unlock")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void newCode(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal admin, @RequestBody @Valid ReasonBody body) {
        visits.newCode(id, admin, body.reason());
    }
}
