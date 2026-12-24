package com.tasker.visit;

import com.tasker.job.JobAccess;
import com.tasker.job.JobAccess.Opened;
import com.tasker.job.JobStep;
import com.tasker.job.WorkViews;
import com.tasker.model.Job;
import com.tasker.model.JobStatus;
import com.tasker.payment.Charges;
import com.tasker.payment.Settlements;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;


/** A quote job that ends with the visit only. Labour money goes back, and the provider can get the call-out fee, without commission (A-11). */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class CallOut {

    private final JobAccess access;
    private final OpenVisits visits;
    private final Charges charges;
    private final Settlements settlements;
    private final WorkViews works;

    CallOut(JobAccess access, OpenVisits visits, Charges charges, Settlements settlements, WorkViews works) {
        this.access = access;
        this.visits = visits;
        this.charges = charges;
        this.settlements = settlements;
        this.works = works;
    }

    /** The provider gets the fee, and the job is over. */
    public void keep(Opened opened, JobStep step) {
        Job job = opened.job();
        end(job);
        settlements.toProvider(job.getId(), job.getProvider().getId(), job.getPriceKes(), "VISIT");
        access.move(opened, step, JobStatus.COMPLETED);
    }

    /** The fee stays held until the client confirms, the time passes, or an admin decides. */
    public void wait(Opened opened, JobStep step) {
        end(opened.job());
        works.finished(opened.job());
        access.move(opened, step, JobStatus.AWAITING_CONFIRMATION);
    }

    private void end(Job job) {
        int labour = settlements.held(job.getId()) - job.getPriceKes();
        if (labour > 0) {
            settlements.refund(job.getId(), labour, "LABOUR");
        }
        charges.close(job.getId());
        visits.close(job.getId());
        job.setVisitOnly(true);
    }
}
