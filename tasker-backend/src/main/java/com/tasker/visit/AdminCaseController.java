package com.tasker.visit;

import com.tasker.security.UserPrincipal;
import com.tasker.visit.Cases.ApprovalView;
import com.tasker.visit.Cases.CaseView;
import com.tasker.visit.Cases.Outcome;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** The admin's queue (see SecurityConfig). 200: done. 202: waits for a second admin, or 24 hours. */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminCaseController {

    record DecideBody(@NotNull(message = "Choose what happens.") Outcome outcome, Integer refundKes, Instant newTime,
                      @NotBlank(message = "Write a reason.") @Size(max = 500) String reason) {}
    record ReasonBody(@NotBlank(message = "Write a reason.") @Size(max = 500) String reason) {}

    record ContactBody(@NotNull(message = "Did you reach the client?") Boolean reached, @NotBlank(message = "Write what happened.") @Size(max = 500) String note) {}

    private final Cases cases;
    private final AdminQueue queue;
    private final AdminJobs jobs;

    AdminCaseController(Cases cases, AdminQueue queue, AdminJobs jobs) {
        this.queue = queue;
        this.jobs = jobs;
        this.cases = cases;
    }

    @GetMapping("/queue")
    List<AdminQueue.Item> queue() {
        return queue.all();
    }

    @GetMapping("/jobs/{id}")
    AdminJobs.History history(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal admin) {
        return jobs.history(id, admin);
    }

    @GetMapping("/cases/{id}")
    AdminJobs.Detail detail(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal admin) {
        return jobs.detail(id, admin);
    }

    @PostMapping("/cases/{id}/contact-attempts")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void contacted(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal admin, @RequestBody @Valid ContactBody body) {
        cases.contacted(id, admin, body.reached(), body.note());
    }

    @PostMapping("/cases/{id}/ask-evidence")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void askEvidence(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal admin) {
        cases.askEvidence(id, admin);
    }

    @GetMapping("/cases")
    List<CaseView> open() {
        return cases.open();
    }

    @PostMapping("/cases/{id}/decide")
    ResponseEntity<Void> decide(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal admin, @RequestBody @Valid DecideBody body) {
        return answer(cases.decide(id, admin, body.outcome(), body.refundKes(), body.newTime(), body.reason()));
    }

    @PostMapping("/jobs/{id}/cancel")
    ResponseEntity<Void> cancel(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal admin, @RequestBody @Valid ReasonBody body) {
        return answer(cases.cancelJob(id, admin, body.reason()));
    }

    @GetMapping("/approvals")
    List<ApprovalView> approvals() {
        return cases.waitingApprovals();
    }

    @PostMapping("/approvals/{id}/approve")
    void approve(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal admin, @RequestBody @Valid ReasonBody body) {
        cases.approve(id, admin, body.reason());
    }

    @PostMapping("/approvals/{id}/refuse")
    void refuse(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal admin, @RequestBody @Valid ReasonBody body) {
        cases.refuse(id, admin, body.reason());
    }

    private static ResponseEntity<Void> answer(boolean done) {
        return ResponseEntity.status(done ? HttpStatus.OK : HttpStatus.ACCEPTED).build();
    }
}
