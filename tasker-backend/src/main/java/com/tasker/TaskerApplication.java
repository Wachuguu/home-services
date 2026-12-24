package com.tasker;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

/** The server starts here. Scheduled work runs inside it too (see BackgroundWork). */
@SpringBootApplication
@EnableJpaAuditing(dateTimeProviderRef = "auditTime")
public class TaskerApplication {
    public static void main(String[] args) {
        SpringApplication.run(TaskerApplication.class, args);
    }
}
