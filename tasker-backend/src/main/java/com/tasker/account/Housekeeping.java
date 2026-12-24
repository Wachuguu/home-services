package com.tasker.account;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Every night: remove ended sessions, used codes and old counts. We keep no login history longer than needed. */
@Component
public class Housekeeping {

    private final Sessions sessions;
    private final Codes codes;
    private final Attempts attempts;

    public Housekeeping(Sessions sessions, Codes codes, Attempts attempts) {
        this.sessions = sessions;
        this.codes = codes;
        this.attempts = attempts;
    }

    @Scheduled(cron = "0 30 3 * * *", zone = "Africa/Nairobi")
    @Transactional
    public void clean() {
        sessions.deleteOld();
        codes.deleteOld();
        attempts.deleteOld();
    }
}
