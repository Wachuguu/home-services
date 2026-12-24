package com.tasker.visit;

import com.tasker.catalogue.Settings;
import com.tasker.exception.ApiException;
import com.tasker.visit.OpenVisits.Visit;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;

/** Is the provider's phone near the job? Asked at three moments only. The answer never blocks a job: it is written down for review. */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class Places {

    enum Moment { SET_OFF, ARRIVE, CLIENT_NOT_AVAILABLE }

    /** What the phone says. {@code accuracyM}: how far off it may be, by its own account. */
    public record Location(@NotNull @Min(-90) @Max(90) Double latitude, @NotNull @Min(-180) @Max(180) Double longitude, @Min(0) Double accuracyM) {}

    /** More is not believed. Otherwise a phone could claim to be vague and be right everywhere. */
    private static final int MOST_ACCURACY_M = 1000;

    private final Settings settings;
    private final JdbcClient db;
    private final Clock clock;

    Places(Settings settings, JdbcClient db, Clock clock) {
        this.settings = settings;
        this.db = db;
        this.clock = clock;
    }

    /** At the door we ask once more before going on without a location. */
    static void askOnce(Location location, boolean withoutLocation) {
        if (location == null && !withoutLocation) {
            throw new ApiException(HttpStatus.CONFLICT, "LOCATION_MISSING",
                    "We could not see where you are. Turn on location and try again. If it still does not work, you can go on without it.");
        }
    }

    /** A client without an exact place gave an area, so then anywhere in that area fits. */
    void check(Visit visit, Moment moment, Location location) {
        int limit = settings.get(moment == Moment.SET_OFF ? "set_off_distance_m" : "arrival_distance_m");
        Integer distance = location == null ? null : db.sql("SELECT greatest(0, ST_Distance(coalesce(j.location, a.center), "
                        + "ST_SetSRID(ST_MakePoint(:lon, :lat), 4326)::geography) - CASE WHEN j.location IS NULL THEN a.radius_m ELSE 0 END - :accuracy)::int "
                        + "FROM jobs j JOIN areas a ON a.id = j.area_id WHERE j.id = :job")
                .param("lon", location.longitude()).param("lat", location.latitude())
                .param("accuracy", location.accuracyM() == null ? 0 : Math.min(MOST_ACCURACY_M, location.accuracyM()))
                .param("job", visit.jobId()).query(Integer.class).single();
        db.sql("INSERT INTO location_checks (job_id, visit_id, moment, result, distance_m, limit_m, at) VALUES (?, ?, ?, ?, ?, ?, ?)")
                .params(visit.jobId(), visit.id(), moment.name(), distance == null ? "MISSING" : distance > limit ? "MISMATCH" : "OK",
                        distance, limit, Timestamp.from(clock.instant())).update();
    }
}
