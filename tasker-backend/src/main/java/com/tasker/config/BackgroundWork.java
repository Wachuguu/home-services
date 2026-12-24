package com.tasker.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Deadlines, payment checks and cleaning. Off in automated tests, which start each round themselves. */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "app.background-work", matchIfMissing = true)
public class BackgroundWork {}
