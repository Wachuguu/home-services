package com.tasker.demo;

import com.tasker.exception.ApiException;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

/**
 * Against abuse. Counted in memory, because the whole demo forgets everything every day.
 * Many phones in Kenya share one network address, so the limits per network are high. The totals protect the computer.
 */
@Component
@Profile("demo")
public class DemoLimits {

    static final int VISITORS_PER_NETWORK_AND_HOUR = 60;
    static final int VISITORS_PER_DAY = 600;
    static final int CALLS_PER_PERSON_AND_MINUTE = 180;
    static final int CALLS_PER_NETWORK_AND_MINUTE = 1200;
    static final int CHANGES_PER_PERSON_AND_DAY = 1000;

    private record Count(long window, int times) {}

    private static final int MOST_KEYS = 20_000;

    private final Map<String, Count> counts = new HashMap<>();
    private final Clock clock;

    DemoLimits(Clock clock) {
        this.clock = clock;
    }

    void newVisitor(String network) {
        if (over("visitor:" + network, Duration.ofHours(1), VISITORS_PER_NETWORK_AND_HOUR) || over("visitors", Duration.ofDays(1), VISITORS_PER_DAY)) {
            throw stop("The demo is very busy. Please try again later.");
        }
    }

    /** @param who the visitor, or the network of someone who has not started */
    void call(String who, boolean visitor, boolean changes) {
        if (over("call:" + who, Duration.ofMinutes(1), visitor ? CALLS_PER_PERSON_AND_MINUTE : CALLS_PER_NETWORK_AND_MINUTE)
                || visitor && changes && over("change:" + who, Duration.ofDays(1), CHANGES_PER_PERSON_AND_DAY)) {
            throw stop("That is a lot at once. Please wait a minute.");
        }
    }

    private synchronized boolean over(String key, Duration length, int most) {
        long window = clock.millis() / length.toMillis();
        if (counts.size() >= MOST_KEYS) counts.values().removeIf(count -> count.window() != clock.millis() / Duration.ofMinutes(1).toMillis());
        Count now = counts.merge(key, new Count(window, 1), (old, one) -> old.window() == window ? new Count(window, old.times() + 1) : one);
        return now.times() > most;
    }

    private static ApiException stop(String message) {
        return new ApiException(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_TRIES", message);
    }
}
