package com.tasker.controller;

import com.tasker.dto.request.InitiatePaymentRequest;
import com.tasker.dto.response.PaymentResponse;
import com.tasker.security.UserPrincipal;
import com.tasker.service.PaymentService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/** Asks for a payment and shows it. The server decides the amount. Group 4 of docs/PLAN.md replaces this with charges and refunds. */
@RestController
@RequestMapping("/api/v1/payments")
public class PaymentController {

    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @PostMapping("/initiate")
    public ResponseEntity<PaymentResponse> initiatePayment(@AuthenticationPrincipal UserPrincipal principal,
                                                           @RequestBody @Valid InitiatePaymentRequest request) {
        return ResponseEntity.ok(paymentService.initiatePayment(principal, request));
    }

    @GetMapping("/{jobId}")
    public ResponseEntity<PaymentResponse> getPaymentByJobId(@PathVariable UUID jobId,
                                                             @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(paymentService.getPaymentByJobId(jobId, principal));
    }
}
