package com.tasker.work;

import com.tasker.job.JobViews.View;
import com.tasker.security.UserPrincipal;
import com.tasker.work.Changes.Kind;
import com.tasker.work.Changes.Reason;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.Instant;
import java.util.UUID;

/** From the start code to "Finished". Who may do what is decided in JobAccess and JobRules, not here. */
@RestController
@RequestMapping("/api/v1")
public class WorkController {

    record QuoteBody(@NotNull(message = "Write the price for the labour.") Integer labour, @Size(max = 500, message = "Use at most 500 letters.") String note) {}
    record DeclineBody(Reason reason, Boolean visitConfirmed) {}
    record TimeBody(@NotNull(message = "Choose a day and time.") Instant time) {}
    record TextBody(@NotBlank(message = "Write what happened.") @Size(max = 500, message = "Use at most 500 letters.") String text) {}
    record ProblemBody(com.tasker.visit.CaseQueue.Problem kind, @Size(max = 500, message = "Use at most 500 letters.") String reason) {}
    record ReasonBody(@NotBlank(message = "Write a reason.") @Size(max = 500) String reason) {}

    private final Changes changes;
    private final ReturnVisits returns;
    private final Finishing finishing;
    private final Confirming confirming;
    private final Problems problems;

    WorkController(Changes changes, ReturnVisits returns, Finishing finishing, Confirming confirming, Problems problems) {
        this.problems = problems;
        this.confirming = confirming;
        this.changes = changes;
        this.returns = returns;
        this.finishing = finishing;
    }

    // ---- quotes and changes

    @PostMapping("/jobs/{id}/quote")
    View quote(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal person, @RequestBody @Valid QuoteBody body) {
        return changes.quote(id, person, body.labour(), body.note());
    }

    @PostMapping("/jobs/{id}/leave-without-quote")
    View leave(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal person, @RequestBody @Valid TextBody body) {
        return changes.leave(id, person, body.text());
    }

    /** A form, because the photo comes with it. */
    @PostMapping("/jobs/{id}/changes")
    View change(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal person, @RequestParam Kind type, @RequestParam(required = false) Integer sizeId,
                @RequestParam(required = false) Integer hours, @RequestParam(required = false) Integer labour, @RequestParam(required = false) String reason,
                @RequestParam(required = false) MultipartFile file) throws IOException {
        if (reason != null && reason.length() > 500) {
            throw com.tasker.exception.ApiException.invalid("reason", "Use at most 500 letters.");
        }
        return changes.send(id, person, type, sizeId, hours, labour, reason, bytes(file));
    }

    @PostMapping("/jobs/{id}/changes/{change}/approve")
    View approve(@PathVariable UUID id, @PathVariable UUID change, @AuthenticationPrincipal UserPrincipal person) {
        return changes.approve(id, person, change);
    }

    @PostMapping("/jobs/{id}/changes/{change}/decline")
    View decline(@PathVariable UUID id, @PathVariable UUID change, @AuthenticationPrincipal UserPrincipal person, @RequestBody(required = false) DeclineBody body) {
        return changes.decline(id, person, change, body == null ? null : body.reason(), body != null && Boolean.TRUE.equals(body.visitConfirmed()));
    }

    @PostMapping("/jobs/{id}/changes/{change}/withdraw")
    View withdraw(@PathVariable UUID id, @PathVariable UUID change, @AuthenticationPrincipal UserPrincipal person) {
        return changes.withdraw(id, person, change);
    }

    // ---- the return visit

    @PostMapping("/jobs/{id}/return-visit")
    View propose(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal person, @RequestBody @Valid TimeBody body) {
        return returns.propose(id, person, body.time());
    }

    @PostMapping("/jobs/{id}/return-visit/accept")
    View accept(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal person, @RequestBody @Valid TimeBody body) {
        return returns.accept(id, person, body.time());
    }

    @PostMapping("/jobs/{id}/return-visit/decline")
    View decline(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal person) {
        return returns.decline(id, person);
    }

    @PostMapping("/jobs/{id}/no-parts")
    View noParts(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal person) {
        return returns.noParts(id, person);
    }

    // ---- finishing

    @PostMapping("/jobs/{id}/finish")
    View finish(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal person, @RequestParam(required = false) MultipartFile file) throws IOException {
        return finishing.finish(id, person, bytes(file));
    }

    @PostMapping("/jobs/{id}/confirm")
    View confirm(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal person) {
        return confirming.confirm(id, person);
    }

    @PostMapping("/jobs/{id}/problem")
    View problem(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal person, @RequestBody @Valid ProblemBody body) {
        return problems.report(id, person, body.kind(), body.reason());
    }

    /** A form, because a photo can come with it. */
    @PostMapping("/jobs/{id}/evidence")
    View evidence(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal person, @RequestParam(required = false) String text,
                  @RequestParam(required = false) MultipartFile file) throws IOException {
        if (text != null && text.length() > 500) {
            throw com.tasker.exception.ApiException.invalid("text", "Use at most 500 letters.");
        }
        return problems.tell(id, person, text, bytes(file));
    }

    @PostMapping("/admin/jobs/{id}/problem")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void problemByAdmin(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal admin, @RequestBody @Valid ProblemBody body) {
        problems.reportByAdmin(id, admin, body.kind(), body.reason());
    }

    @PostMapping("/admin/jobs/{id}/freeze")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void freeze(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal admin, @RequestBody @Valid ReasonBody body) {
        problems.freeze(id, admin, true, body.reason());
    }

    @PostMapping("/admin/jobs/{id}/unfreeze")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unfreeze(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal admin, @RequestBody @Valid ReasonBody body) {
        problems.freeze(id, admin, false, body.reason());
    }

    @PostMapping("/jobs/{id}/more-work")
    View moreWork(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal person) {
        return finishing.moreWork(id, person);
    }

    @PostMapping("/jobs/{id}/report-request")
    View reportRequest(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal person, @RequestBody @Valid TextBody body) {
        return finishing.reportRequest(id, person, body.text());
    }

    /** For admins only (see SecurityConfig). */
    @PostMapping("/admin/jobs/{id}/finish")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void finishByAdmin(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal admin, @RequestBody @Valid ReasonBody body) {
        finishing.finishByAdmin(id, admin, body.reason());
    }

    private static byte[] bytes(MultipartFile file) throws IOException {
        return file == null ? null : file.getBytes();
    }
}
