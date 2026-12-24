package com.tasker.provider;

import com.tasker.account.Attempts.Source;
import com.tasker.provider.PayoutNumberChecks.Check;
import com.tasker.provider.PayoutNumberChecks.FileKind;
import com.tasker.security.UserPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.UUID;

/** A payout number that the provider no longer has. */
@RestController
@RequestMapping("/api/v1")
public class PayoutNumberController {

    record Approval(@AssertTrue(message = "Compare the ID with the selfie first.") boolean idChecked, @NotBlank(message = "Write the reason.") @Size(max = 500) String reason) {}
    record Reason(@NotBlank(message = "Write the reason.") @Size(max = 500) String reason) {}

    private final PayoutNumberChecks checks;

    PayoutNumberController(PayoutNumberChecks checks) {
        this.checks = checks;
    }

    /** A form with the photos. 202: a code is on its way to the new phone, so send the same again with the code. 200: an admin looks at it. */
    @PostMapping("/me/payout-number/lost")
    @PreAuthorize("hasRole('PROVIDER')")
    ResponseEntity<Void> lost(@AuthenticationPrincipal UserPrincipal person, @RequestParam String phoneNumber, @RequestParam String password,
                              @RequestParam(required = false) String code, @RequestParam(required = false) MultipartFile idPhoto,
                              @RequestParam(required = false) MultipartFile selfie, HttpServletRequest request) throws IOException {
        return checks.ask(person.getId(), phoneNumber, password, code, bytes(idPhoto), bytes(selfie), new Source(request.getRemoteAddr(), null))
                ? ResponseEntity.ok().build() : ResponseEntity.accepted().build();
    }

    @GetMapping("/admin/payout-numbers/{id}")
    Check check(@PathVariable UUID id) {
        return checks.check(id);
    }

    @GetMapping("/admin/payout-numbers/{id}/files/{kind}")
    ResponseEntity<byte[]> photo(@AuthenticationPrincipal UserPrincipal admin, @PathVariable UUID id, @PathVariable FileKind kind) {
        byte[] photo = checks.open(admin.getId(), id, kind);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("Content-Type", ProviderApplications.photoType(photo)).body(photo);
    }

    @PostMapping("/admin/payout-numbers/{id}/approve")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void approve(@AuthenticationPrincipal UserPrincipal admin, @PathVariable UUID id, @RequestBody @Valid Approval body) {
        checks.approve(admin.getId(), id, body.reason());
    }

    @PostMapping("/admin/payout-numbers/{id}/refuse")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void refuse(@AuthenticationPrincipal UserPrincipal admin, @PathVariable UUID id, @RequestBody @Valid Reason body) {
        checks.refuse(admin.getId(), id, body.reason());
    }

    private static byte[] bytes(MultipartFile file) throws IOException {
        return file == null ? null : file.getBytes();
    }
}
