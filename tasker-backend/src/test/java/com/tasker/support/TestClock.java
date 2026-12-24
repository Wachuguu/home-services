package com.tasker.support;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

/** A clock that only moves when a test moves it. */
public class TestClock extends Clock {

    public static final Instant START = Instant.parse("2027-01-04T06:00:00Z"); // Monday, 9:00 in Nairobi

    private Instant now = START;

    public void advance(Duration time) {
        now = now.plus(time);
    }

    public void reset() {
        now = START;
    }

    @Override
    public Instant instant() {
        return now;
    }

    @Override
    public ZoneId getZone() {
        return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        TestClock source = this;
        return new Clock() {
            @Override public ZoneId getZone() { return zone; }
            @Override public Clock withZone(ZoneId other) { return source.withZone(other); }
            @Override public Instant instant() { return source.instant(); }
        };
    }
}
