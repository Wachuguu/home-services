package com.tasker.controller;

import com.tasker.repository.JobRepository;
import com.tasker.repository.PaymentRepository;
import com.tasker.repository.UserRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Counts for the admin's first screen. Only admins reach /admin (see SecurityConfig). */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminController {

    private final UserRepository users;
    private final JobRepository jobs;
    private final PaymentRepository payments;

    public AdminController(UserRepository users, JobRepository jobs, PaymentRepository payments) {
        this.users = users;
        this.jobs = jobs;
        this.payments = payments;
    }

    @GetMapping("/stats")
    public Map<String, Long> stats() {
        return Map.of("users", users.count(), "jobs", jobs.count(), "payments", payments.count());
    }
}
