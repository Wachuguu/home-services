package com.tasker.payment;

import com.tasker.account.PhoneNumbers;
import com.tasker.exception.ApiException;
import com.tasker.exception.ResourceNotFoundException;
import com.tasker.payment.Payments.*;
import com.tasker.payment.Refunds.AdminRefund;
import com.tasker.payment.Refunds.RefundView;
import com.tasker.security.UserPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.UUID;

/** Paying, refunds, and the door for M-Pesa's messages. Nobody can send an amount: the server knows the price. */
@RestController
@RequestMapping("/api/v1")
public class PaymentController {

    record PayBody(@NotNull UUID chargeId, @NotBlank(message = "Enter the M-Pesa number that pays.") String phoneNumber) {}
    record ReasonBody(@NotBlank(message = "Write a reason.") @Size(max = 500) String reason) {}
    /** @param fixed our own M-Pesa account was repaired */
    record RetryBody(@NotBlank(message = "Write a reason.") @Size(max = 500) String reason, Boolean fixed) {}

    private static final int LONGEST_MESSAGE = 20_000;

    private final Payments payments;
    private final Refunds refunds;
    private final Payouts payouts;
    private final Earnings earnings;
    private final Differences differences;
    private final ObjectMapper json;

    PaymentController(Payments payments, Refunds refunds, Payouts payouts, Earnings earnings, Differences differences, ObjectMapper json) {
        this.payouts = payouts;
        this.earnings = earnings;
        this.differences = differences;
        this.payments = payments;
        this.refunds = refunds;
        this.json = json;
    }

    /** 202: a prompt was sent now. 200: there already is a payment, so nothing was sent. */
    @PostMapping("/jobs/{id}/payments")
    ResponseEntity<PaymentView> pay(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal person,
                                    @RequestHeader("Idempotency-Key") String key, @RequestBody @Valid PayBody body) {
        if (key.isBlank() || key.length() > 100) {
            throw ApiException.invalid("Idempotency-Key", "The app sent something we could not read. Please update the app and try again.");
        }
        Asked asked = payments.ask(id, person, key, body.chargeId(), PhoneNumbers.require(body.phoneNumber()));
        return ResponseEntity.status(asked.sentNow() ? HttpStatus.ACCEPTED : HttpStatus.OK).body(asked.payment());
    }

    @GetMapping("/jobs/{id}/payments")
    Overview overview(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal person) {
        return payments.overview(id, person);
    }

    @GetMapping("/jobs/{id}/refunds")
    List<RefundView> refunds(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal person) {
        return refunds.of(id, person);
    }

    @GetMapping("/me/earnings")
    Earnings.Overview earnings(@AuthenticationPrincipal UserPrincipal person) {
        return earnings.of(person);
    }

    /** Open to everyone, but useless without the secret token. */
    @PostMapping("/hooks/mpesa/{kind}/{token}")
    void message(@PathVariable String kind, @PathVariable String token, @RequestBody String body) {
        String text = (body.length() > LONGEST_MESSAGE ? body.substring(0, LONGEST_MESSAGE) : body).replace("\0", "");
        boolean known = switch (kind) {
            case "stk" -> payments.message(token, text, read(text));
            case "transfer", "transfer-timeout", "transfer-check" -> refunds.message(kind, token, text, read(text)) || payouts.message(kind, token, text, read(text));
            default -> false;
        };
        if (!known) throw new ResourceNotFoundException("Message", "token", "");
    }

    private JsonNode read(String text) {
        try {
            return json.readTree(text);
        } catch (JacksonException e) {
            return json.createObjectNode(); // kept as evidence, but it says nothing
        }
    }

    // ---- admins (see SecurityConfig)

    @GetMapping("/admin/payments")
    List<AdminPayment> all(@RequestParam(required = false) String status) {
        return payments.list(status);
    }

    @PostMapping("/admin/payments/{id}/recheck")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void recheckPayment(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal admin) {
        payments.recheck(id, admin.getId());
    }

    @PostMapping("/admin/payments/{id}/mark-failed")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void markFailed(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal admin, @RequestBody @Valid ReasonBody body) {
        payments.markFailed(id, admin.getId(), body.reason());
    }

    @GetMapping("/admin/refunds")
    List<AdminRefund> allRefunds(@RequestParam(required = false) String status) {
        return refunds.list(status);
    }

    @PostMapping("/admin/refunds/{id}/recheck")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void recheckRefund(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal admin) {
        refunds.recheck(id, admin.getId());
    }

    @PostMapping("/admin/refunds/{id}/retry")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void retry(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal admin, @RequestBody @Valid RetryBody body) {
        refunds.retry(id, admin.getId(), body.reason(), Boolean.TRUE.equals(body.fixed()));
    }

    @GetMapping("/admin/payouts")
    List<Payouts.AdminPayout> allPayouts(@RequestParam(required = false) String status) {
        return payouts.list(status);
    }

    @PostMapping("/admin/payouts/{id}/recheck")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void recheckPayout(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal admin) {
        payouts.recheck(id, admin.getId());
    }

    @PostMapping("/admin/payouts/{id}/retry")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void retryPayout(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal admin, @RequestBody @Valid RetryBody body) {
        payouts.retry(id, admin.getId(), body.reason(), Boolean.TRUE.equals(body.fixed()));
    }

    /** What the nightly check could not explain. */
    @GetMapping("/admin/differences")
    List<Differences.Difference> differences() {
        return differences.open();
    }

    @PostMapping("/admin/differences/{id}/close")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void closeDifference(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal admin, @RequestBody @Valid ReasonBody body) {
        differences.close(id, admin.getId(), body.reason());
    }
}
