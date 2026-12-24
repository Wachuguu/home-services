package com.tasker.job;

import java.util.EnumSet;
import java.util.Set;

/** Who may do what on a job (docs/API.md, section 3). Someone with no part in the job gets "not found". */
public enum JobAction {

    VIEW(false, JobRole.CLIENT, JobRole.PROVIDER, JobRole.ADMIN),
    CHOOSE_PROVIDER(true, JobRole.CLIENT),
    PAY(true, JobRole.CLIENT),
    VIEW_PAYMENTS(false, JobRole.CLIENT, JobRole.ADMIN),
    START(true, JobRole.PROVIDER),
    FINISH(true, JobRole.PROVIDER),
    CANCEL(true, JobRole.CLIENT);

    /** A person's part in one particular job. */
    public enum JobRole { CLIENT, PROVIDER, ADMIN }

    private final boolean changesJob;
    private final Set<JobRole> allowed;

    JobAction(boolean changesJob, JobRole first, JobRole... others) {
        this.changesJob = changesJob;
        this.allowed = EnumSet.of(first, others);
    }

    boolean allows(JobRole role) {
        return allowed.contains(role);
    }

    boolean changesJob() {
        return changesJob;
    }
}
