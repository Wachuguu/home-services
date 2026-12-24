package com.tasker.service;

import com.tasker.job.JobAccess;
import com.tasker.job.JobAction;
import com.tasker.security.UserPrincipal;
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
import com.tasker.repository.JobRepository;
import com.tasker.repository.PaymentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class PaymentService {

    private final PaymentRepository paymentRepository;
    private final JobRepository jobRepository;
    private final PaymentGateway paymentGateway;
    private final NotificationService notificationService;
    private final JobAccess jobAccess;
    private final Clock clock;

    public PaymentService(PaymentRepository paymentRepository, JobRepository jobRepository,
                          PaymentGateway paymentGateway, NotificationService notificationService,
                          JobAccess jobAccess, Clock clock) {
        this.paymentRepository = paymentRepository;
        this.jobRepository = jobRepository;
        this.paymentGateway = paymentGateway;
        this.notificationService = notificationService;
        this.jobAccess = jobAccess;
        this.clock = clock;
    }

    @Transactional
    public PaymentResponse initiatePayment(UserPrincipal person, InitiatePaymentRequest request) {
        Job job = jobAccess.open(request.jobId(), person, JobAction.PAY);

        if (job.getStatus() == JobStatus.COMPLETED || job.getStatus() == JobStatus.CANCELLED) {
            throw new InvalidJobStateException("This job is finished or cancelled, so it cannot be paid.");
        }

        GatewayResult result = paymentGateway.requestPayment(
                request.phoneNumber(), request.amount(), job.getId().toString());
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
                .amount(request.amount())
                .status(PaymentStatus.PENDING)
                .mpesaCheckoutRequestId(checkoutRequestId)
                .build();

        payment = paymentRepository.save(payment);
        return PaymentResponse.fromEntity(payment);
    }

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

                Job job = payment.getJob();
                job.setStatus(JobStatus.IN_PROGRESS);
                jobRepository.save(job);
                
                notificationService.sendNotification(job.getClient().getId(), 
                    "Payment Successful", "Your payment for job " + job.getTitle() + " has been held in escrow.", null);
                notificationService.sendNotification(job.getProvider().getId(), 
                    "Job Started", "Client has escrowed the payment for " + job.getTitle() + ". You can begin.", null);
            } else {
                payment.setStatus(PaymentStatus.FAILED);
            }

            paymentRepository.save(payment);
        } catch (Exception e) {
            // Log error
        }
    }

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
        jobAccess.open(jobId, person, JobAction.VIEW_PAYMENTS);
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
