package com.tasker.config;

import org.springframework.data.auditing.DateTimeProvider;
import java.util.Optional;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/** Everything asks this clock for the time, so that tests can move it. */
@Configuration
public class ClockConfig {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    /** Fills in "created at" and "updated at". */
    @Bean
    public DateTimeProvider auditTime(Clock clock) {
        return () -> Optional.of(clock.instant());
    }
}
