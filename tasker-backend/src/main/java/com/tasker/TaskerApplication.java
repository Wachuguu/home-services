package com.tasker;

import org.springframework.boot.SpringApplication;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

@EnableScheduling
@SpringBootApplication
@EnableJpaAuditing(dateTimeProviderRef = "auditTime")
public class TaskerApplication {
    public static void main(String[] args) {
        SpringApplication.run(TaskerApplication.class, args);
    }
}
