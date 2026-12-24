package com.tasker.work;

import com.tasker.catalogue.Catalogue.PricingType;
import com.tasker.catalogue.Settings;
import com.tasker.job.ClientEvidence;
import com.tasker.model.Job;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

/** Why a silent client is not enough to pay the provider (docs/FLOWS.md, section 6). An admin looks first. */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class PayoutStops implements com.tasker.job.PayoutForecast {

    public enum Reason { LOCATION, OPEN_CASE, FAST, NOT_INFORMED, NEW_PROVIDER, ADMIN }

    private final ClientEvidence evidence;
    private final Settings settings;
    private final JdbcClient db;

    PayoutStops(ClientEvidence evidence, Settings settings, JdbcClient db) {
        this.evidence = evidence;
        this.settings = settings;
        this.db = db;
    }

    Set<Reason> of(Job job) {
        UUID id = job.getId();
        Set<Reason> reasons = EnumSet.noneOf(Reason.class);
        boolean byAdmin = yes("SELECT EXISTS (SELECT 1 FROM visits WHERE job_id = :job AND started_by_admin) "
                + "OR EXISTS (SELECT 1 FROM job_events WHERE job_id = :job AND step = 'FINISH' AND role = 'ADMIN')", id);
        if (byAdmin) reasons.add(Reason.ADMIN);
        // For each visit, the last check at the door. No check at all counts as missing, except when an admin started the job.
        if (yes("SELECT EXISTS (SELECT 1 FROM visits v WHERE v.job_id = :job AND v.arrived_at IS NOT NULL AND NOT v.started_by_admin AND coalesce((SELECT result FROM location_checks c "
                + "WHERE c.visit_id = v.id AND c.moment = 'ARRIVE' ORDER BY c.id DESC LIMIT 1), 'MISSING') <> 'OK')", id)) reasons.add(Reason.LOCATION);
        if (yes("SELECT EXISTS (SELECT 1 FROM cases WHERE job_id = :job AND status = 'OPEN')", id)) reasons.add(Reason.OPEN_CASE);
        if (isFast(job)) reasons.add(Reason.FAST);
        if (!evidence.isComplete(id)) reasons.add(Reason.NOT_INFORMED);
        if (isNew(job.getProvider().getId())) reasons.add(Reason.NEW_PROVIDER);
        return reasons;
    }

    /** The client who asks is informed by asking. */
    @Override
    public boolean willBeChecked(Job job) {
        Set<Reason> reasons = of(job);
        reasons.remove(Reason.NOT_INFORMED);
        return !reasons.isEmpty();
    }

    /** Fewer than 3 different clients whose job was confirmed by the client, or fully approved by an admin (A-18). */
    public boolean isNew(UUID providerId) {
        return db.sql("SELECT count(DISTINCT j.client_id) FROM jobs j JOIN job_events e ON e.job_id = j.id AND e.to_status = 'COMPLETED' WHERE j.provider_id = ? AND "
                        + "(e.role = 'CLIENT' AND e.step IN ('CONFIRM', 'DECLINE_QUOTE') OR e.role = 'ADMIN' AND e.step = 'DECIDE' "
                        + "AND EXISTS (SELECT 1 FROM cases c WHERE c.job_id = j.id AND c.outcome = 'PAY'))")
                .param(providerId).query(Integer.class).single() < settings.get("new_provider_jobs");
    }

    private boolean isFast(Job job) {
        if (job.getPricingType() == PricingType.QUOTE) {
            // From the first arrival to the first price, also when the client declined it
            boolean fastQuote = yes("SELECT EXISTS (SELECT 1 FROM changes WHERE job_id = :job AND kind = 'LABOUR' AND sent_at < "
                    + "(SELECT min(arrived_at) FROM visits WHERE job_id = :job) + make_interval(mins => " + settings.get("fast_quote_visit_minutes") + "))", job.getId());
            return fastQuote || !job.isVisitOnly() && worked(job) < settings.get("fast_quote_labour_minutes") * 60L;
        }
        if (job.getPricingType() == PricingType.HOURLY) {
            int booked = job.getHours() * 3600;
            long used = db.sql("SELECT extract(epoch FROM j.finished_at - (SELECT min(arrived_at) FROM visits WHERE job_id = j.id))::bigint FROM jobs j WHERE j.id = ?")
                    .param(job.getId()).query(Long.class).single();
            return Finishing.mostlyUnused(booked, (int) Math.max(0, booked - used), settings.get("fast_hourly_unused_percent"));
        }
        int expected = db.sql("SELECT expected_hours FROM service_sizes WHERE id = ?").param(job.getSizeId()).query(Integer.class).single();
        return worked(job) * 100 < expected * 3600L * settings.get("fast_fixed_percent");
    }

    /** Seconds of work. The time between two visits does not count. */
    private long worked(Job job) {
        return db.sql("SELECT coalesce(sum(extract(epoch FROM until - at)), 0)::bigint FROM (SELECT at, to_status, lead(at) OVER (ORDER BY id) AS until "
                + "FROM job_events WHERE job_id = ?) e WHERE to_status = 'IN_PROGRESS'").param(job.getId()).query(Long.class).single();
    }

    private boolean yes(String question, UUID job) {
        return db.sql(question).param("job", job).query(Boolean.class).single();
    }
}
