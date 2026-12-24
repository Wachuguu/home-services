package com.tasker.service;

import com.tasker.job.JobAccess;
import com.tasker.job.JobStep;
import com.tasker.security.UserPrincipal;
import java.math.BigDecimal;
import java.time.Clock;
import com.tasker.payment.GatewayResult;
import com.tasker.payment.PaymentGateway;
import com.tasker.dto.request.InitiatePaymentRequest;
import com.tasker.dto.response.PaymentResponse;
import com.tasker.exception.InvalidJobStateException;
import com.tasker.exception.PaymentException;
import com.tasker.exception.ResourceNotFoundException;
import com.tasker.model.Job;
import com.tasker.model.JobStatus;
import com.tasker.model.Payment;
import com.tasker.model.PaymentStatus;
import com.tasker.repository.PaymentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Asks M-Pesa for the agreed price and keeps what M-Pesa answered. An unclear answer is saved as waiting, never as paid. */
@Service
public class PaymentService {

    private final PaymentRepository paymentRepository;
    private final PaymentGateway paymentGateway;
    private final NotificationService notificationService;
    private final JobAccess jobAccess;
    private final Clock clock;

    public PaymentService(PaymentRepository paymentRepository,
                          PaymentGateway paymentGateway, NotificationService notificationService,
                          JobAccess jobAccess, Clock clock) {
        this.paymentRepository = paymentRepository;
        this.paymentGateway = paymentGateway;
        this.notificationService = notificationService;
        this.jobAccess = jobAccess;
        this.clock = clock;
    }

    /** Only after the provider accepted, and only for the price saved on the job. */
    @Transactional
    public PaymentResponse initiatePayment(UserPrincipal person, InitiatePaymentRequest request) {
        Job job = jobAccess.lock(request.jobId(), person, JobStep.PAY).job();
        BigDecimal amount = BigDecimal.valueOf(job.getPriceKes());

        GatewayResult result = paymentGateway.requestPayment(
                request.phoneNumber(), amount, job.getId().toString());
        String checkoutRequestId = switch (result) {
            case GatewayResult.Accepted accepted -> accepted.reference();
            case GatewayResult.Rejected rejected ->
                    throw new PaymentException("M-Pesa did not take the request. You have not paid. Please try again.");
            case GatewayResult.Unknown unknown -> null; // saved as waiting, and never counted as paid
        };

        Payment payment = Payment.builder()
                .job(job)
                .client(job.getClient())
                .provider(job.getProvider())
                .amount(amount)
                .status(PaymentStatus.PENDING)
                .mpesaCheckoutRequestId(checkoutRequestId)
                .build();

        payment = paymentRepository.save(payment);
        return PaymentResponse.fromEntity(payment);
    }

    /** M-Pesa's result for a payment request. Moves an accepted job to BOOKED (J6). */
    @Transactional
    public void handleSTKCallback(Map<String, Object> callbackData) {
        try {
            Map<String, Object> body = (Map<String, Object>) callbackData.get("Body");
            Map<String, Object> stkCallback = (Map<String, Object>) body.get("stkCallback");
            String checkoutRequestId = (String) stkCallback.get("CheckoutRequestID");
            Integer resultCode = (Integer) stkCallback.get("ResultCode");

            Payment payment = paymentRepository.findByMpesaCheckoutRequestId(checkoutRequestId)
                    .orElseThrow(() -> new ResourceNotFoundException("Payment", "checkoutRequestId", checkoutRequestId));

            if (resultCode == 0) {
                payment.setStatus(PaymentStatus.HELD);
                payment.setEscrowHeldAt(clock.instant());
                
                payment.setMpesaReceiptNumber(receiptNumber(stkCallback));

                JobAccess.Opened opened = jobAccess.lockForSystem(payment.getJob().getId());
                Job job = opened.job();
                if (job.getStatus() == JobStatus.ACCEPTED) {
                    jobAccess.move(opened, JobStep.PAYMENT_CONFIRMED, JobStatus.BOOKED);
                    notificationService.sendNotification(job.getClient().getId(), "Paid", "Your booking is paid.", null);
                    notificationService.sendNotification(job.getProvider().getId(), "Booked", "The client has paid.", null);
                }
            } else {
                payment.setStatus(PaymentStatus.FAILED);
            }

            paymentRepository.save(payment);
        } catch (Exception e) {
            // Log error
        }
    }

    /** Sends held money to the provider. Not connected to anything yet: payouts are Group 6 of docs/PLAN.md. */
    @Transactional
    public PaymentResponse releasePayment(UUID jobId) {
        Payment payment = paymentRepository.findByJobId(jobId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment", "jobId", jobId));

        if (payment.getStatus() != PaymentStatus.HELD) {
            throw new InvalidJobStateException("There is no held payment for this job.");
        }

        String providerPhone = payment.getProvider().getPhoneNumber();
        if (!(paymentGateway.payOut(providerPhone, payment.getAmount(), "Job completed") instanceof GatewayResult.Accepted)) {
            throw new PaymentException("The payout was not accepted. The money is still held.");
        }

        payment.setStatus(PaymentStatus.RELEASED);
        payment.setReleasedAt(clock.instant());
        payment = paymentRepository.save(payment);

        return PaymentResponse.fromEntity(payment);
    }

    @Transactional
    public void handleB2CCallback(Map<String, Object> resultData) {
        // Handle B2C result
    }

    @Transactional(readOnly = true)
    public PaymentResponse getPaymentByJobId(UUID jobId, UserPrincipal person) {
        jobAccess.viewPayments(jobId, person);
        Payment payment = paymentRepository.findByJobId(jobId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment", "jobId", jobId));
        return PaymentResponse.fromEntity(payment);
    }

    private static String receiptNumber(Map<String, Object> stkCallback) {
        if (stkCallback.get("CallbackMetadata") instanceof Map<?, ?> metadata
                && metadata.get("Item") instanceof List<?> items) {
            for (Object item : items) {
                if (item instanceof Map<?, ?> entry && "MpesaReceiptNumber".equals(entry.get("Name"))) {
                    return String.valueOf(entry.get("Value"));
                }
            }
        }
        return null;
    }
}
