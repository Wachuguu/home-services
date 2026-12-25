package com.tasker.demo;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Every night the server stops. Its start script (demo/start.sh) then throws the whole database away and begins
 * with an empty one and new secrets. So nothing can be forgotten, also not in tables that refuse to delete.
 */
@Component
@Profile("demo")
public class DemoReset {

    private static final Logger log = LoggerFactory.getLogger(DemoReset.class);

    private final ApplicationContext app;

    DemoReset(ApplicationContext app) {
        this.app = app;
    }

    @Scheduled(cron = "${app.demo.clean-at}", zone = "Africa/Nairobi")
    void clean() {
        log.info("The demo forgets everybody and starts again");
        Thread.ofPlatform().start(() -> System.exit(SpringApplication.exit(app)));
    }
}
