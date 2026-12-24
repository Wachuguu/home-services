package com.tasker.controller;

import com.tasker.repository.JobRepository;
import com.tasker.repository.UserRepository;
import org.springframework.jdbc.core.simple.JdbcClient;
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
    private final JdbcClient db;

    public AdminController(UserRepository users, JobRepository jobs, JdbcClient db) {
        this.users = users;
        this.jobs = jobs;
        this.db = db;
    }

    @GetMapping("/stats")
    public Map<String, Long> stats() {
        return Map.of("users", users.count(), "jobs", jobs.count(), "payments", db.sql("SELECT count(*) FROM payment_attempts WHERE status = 'SUCCEEDED'").query(Long.class).single());
    }
}
