package com.tasker.provider;

import com.tasker.provider.ProviderApplications.Details;
import com.tasker.provider.ProviderApplications.FileKind;
import com.tasker.provider.ProviderApplications.Summary;
import com.tasker.security.UserPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/** Only admins reach /admin (see SecurityConfig). */
@RestController
@RequestMapping("/api/v1/admin/providers")
public class AdminProviderController {

    record Reason(@NotBlank(message = "Write the reason.") @Size(max = 500) String reason) {}

    record Approval(@AssertTrue(message = "Compare the ID with the selfie first.") boolean idChecked,
                    @AssertTrue(message = "Call both referees first.") boolean refereesCalled,
                    @NotBlank(message = "Write the reason.") @Size(max = 500) String reason) {}

    private final ProviderApplications applications;

    public AdminProviderController(ProviderApplications applications) {
        this.applications = applications;
    }

    @GetMapping
    List<Summary> list(@RequestParam(defaultValue = "PENDING") String status) {
        return applications.list(status);
    }

    @GetMapping("/{id}")
    Details details(@PathVariable UUID id) {
        return applications.details(id);
    }

    @GetMapping("/{id}/files/{kind}")
    ResponseEntity<byte[]> photo(@AuthenticationPrincipal UserPrincipal admin, @PathVariable UUID id, @PathVariable FileKind kind) {
        byte[] photo = applications.openPhoto(admin.getId(), id, kind);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header("Content-Type", ProviderApplications.photoType(photo)).body(photo);
    }

    @PostMapping("/{id}/approve")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void approve(@AuthenticationPrincipal UserPrincipal admin, @PathVariable UUID id, @RequestBody @Valid Approval body) {
        applications.approve(admin.getId(), id, body.reason());
    }

    @PostMapping("/{id}/reject")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void reject(@AuthenticationPrincipal UserPrincipal admin, @PathVariable UUID id, @RequestBody @Valid Reason body) {
        applications.reject(admin.getId(), id, body.reason());
    }

    @PostMapping("/{id}/suspend")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void suspend(@AuthenticationPrincipal UserPrincipal admin, @PathVariable UUID id, @RequestBody @Valid Reason body) {
        applications.setSuspended(admin.getId(), id, true, body.reason());
    }

    @PostMapping("/{id}/unsuspend")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unsuspend(@AuthenticationPrincipal UserPrincipal admin, @PathVariable UUID id, @RequestBody @Valid Reason body) {
        applications.setSuspended(admin.getId(), id, false, body.reason());
    }
}
