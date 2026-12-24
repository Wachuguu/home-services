package com.tasker.account;

import com.tasker.provider.ProviderApplications;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Every night: remove ended sessions, used codes, old counts, and ID photos 7 days after the decision. We keep no login history longer than needed. */
@Component
public class Housekeeping {

    private final Sessions sessions;
    private final Codes codes;
    private final Attempts attempts;
    private final ProviderApplications applications;

    public Housekeeping(Sessions sessions, Codes codes, Attempts attempts, ProviderApplications applications) {
        this.applications = applications;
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
        applications.deleteOldPhotos();
    }
}
