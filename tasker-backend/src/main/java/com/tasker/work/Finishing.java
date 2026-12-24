package com.tasker.work;

import com.tasker.admin.AdminActions;
import com.tasker.exception.ApiException;
import com.tasker.job.JobAccess;
import com.tasker.job.JobAccess.Opened;
import com.tasker.job.JobMessages;
import com.tasker.job.JobPhotos;
import com.tasker.job.JobRules;
import com.tasker.job.JobRules.Role;
import com.tasker.job.JobStep;
import com.tasker.job.JobViews;
import com.tasker.job.JobViews.View;
import com.tasker.job.WorkViews;
import com.tasker.model.Job;
import com.tasker.model.JobStatus;
import com.tasker.security.UserPrincipal;
import com.tasker.visit.CaseQueue;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

import static com.tasker.job.JobMessages.firstName;

/** "Finished", and what the client can still ask for on an hourly job (J25, J26, A-24). Confirming and paying come after this. */
@Service
@Transactional
public class Finishing {

    private final JobAccess access;
    private final JobViews views;
    private final WorkViews works;
    private final JobPhotos photos;
    private final Changes changes;
    private final ReturnVisits returns;
    private final CaseQueue cases;
    private final JobMessages messages;
    private final AdminActions actions;
    private final Clock clock;

    Finishing(JobAccess access, JobViews views, WorkViews works, JobPhotos photos, Changes changes, ReturnVisits returns, CaseQueue cases, JobMessages messages,
              AdminActions actions, Clock clock) {
        this.access = access;
        this.views = views;
        this.works = works;
        this.photos = photos;
        this.changes = changes;
        this.returns = returns;
        this.cases = cases;
        this.messages = messages;
        this.actions = actions;
        this.clock = clock;
    }

    /** More than this part of the paid time was not used, so an admin looks before the provider is paid without the client's answer. */
    public static boolean mostlyUnused(int booked, int unused, int percent) {
        return unused * 100L > (long) booked * percent;
    }

    public View finish(UUID jobId, UserPrincipal person, byte[] photo) {
        Opened opened = access.lock(jobId, person);
        if (opened.role() == Role.PROVIDER && opened.job().getStatus() == JobStatus.AWAITING_CONFIRMATION && !opened.job().isVisitOnly()) {
            return views.view(opened); // the same tap again
        }
        if (opened.role() == Role.ADMIN) {
            throw new org.springframework.security.access.AccessDeniedException("Admins finish a job with a reason, elsewhere");
        }
        access.check(opened, JobStep.FINISH);
        if (photo == null || photo.length == 0) {
            throw ApiException.invalid("file", "Add a photo of the finished work.");
        }
        photos.addFor(opened, "FINISH", photo);
        end(opened);
        return views.view(opened);
    }

    /** The normal proof is missing, so such a job is never paid out by itself. */
    public void finishByAdmin(UUID jobId, UserPrincipal admin, String reason) {
        end(access.lock(jobId, admin, JobStep.FINISH));
        actions.record(admin.getId(), "JOB_FINISHED", jobId, reason);
    }

    private void end(Opened opened) {
        Job job = opened.job();
        changes.close(job.getId(), "EXPIRED");
        returns.clear(job.getId());
        works.finished(job);
        cases.dropNotFinished(job.getId());
        access.move(opened, JobStep.FINISH, JobStatus.AWAITING_CONFIRMATION);
        View view = views.view(opened);
        String name = firstName(job.getProvider());
        messages.sms(job.getClient(), view.work().finish().early()
                ? name + " finished " + time(view.work().finish().minutesLeft()) + " early. You booked " + job.getHours() + " hours. Open Zeidi to say that it is fine, or ask for more work."
                : name + " says the " + job.getService().getName() + " job is finished. Open Zeidi to check it.");
    }

    private static String time(int minutes) {
        int hours = minutes / 60, rest = minutes % 60;
        String text = hours == 0 ? "" : hours == 1 ? "1 hour" : hours + " hours";
        return rest == 0 ? text : (text.isEmpty() ? "" : text + " ") + rest + " minutes";
    }

    /** The same kind of work, until the paid time ends. */
    public View moreWork(UUID jobId, UserPrincipal person) {
        Opened opened = access.lock(jobId, person, JobStep.MORE_WORK);
        Job job = opened.job();
        if (job.isVisitOnly() || !works.mayAskForMore(job.getFinishedAt(), works.paidUntil(job, works.startedAt(jobId)))) {
            throw JobRules.notNow();
        }
        job.setFinishedAt(null);
        job.setConfirmBy(null);
        access.move(opened, JobStep.MORE_WORK, JobStatus.IN_PROGRESS);
        messages.sms(job.getProvider(), firstName(job.getClient()) + " has more work for the time that is left. Open Zeidi to see until when. "
                + "If it is not the same kind of work, you can report it there.");
        return views.view(opened);
    }

    /** The provider thinks that the extra request is not reasonable. An admin looks at it. */
    public View reportRequest(UUID jobId, UserPrincipal person, String text) {
        Opened opened = access.lock(jobId, person, JobStep.REPORT_REQUEST);
        if (!works.askedForMore(jobId)) {
            throw JobRules.notNow();
        }
        cases.open(jobId, opened.job().getProvider().getId(), CaseQueue.Kind.ODD_REQUEST, null, clock.instant(), text.strip());
        access.move(opened, JobStep.REPORT_REQUEST, JobStatus.IN_PROGRESS);
        return views.view(opened);
    }
}
