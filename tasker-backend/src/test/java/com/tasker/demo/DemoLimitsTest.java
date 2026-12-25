package com.tasker.demo;

import com.tasker.support.TestClock;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DemoLimitsTest {

    private final TestClock clock = new TestClock();
    private final DemoLimits limits = new DemoLimits(clock);

    @Test
    void newVisitorsFromOneNetworkAreLimitedForAnHour() {
        for (int i = 0; i < DemoLimits.VISITORS_PER_NETWORK_AND_HOUR; i++) limits.newVisitor("a");
        assertThatThrownBy(() -> limits.newVisitor("a")).hasMessageContaining("busy");
        assertThatCode(() -> limits.newVisitor("b")).doesNotThrowAnyException();
        clock.advance(Duration.ofHours(1));
        assertThatCode(() -> limits.newVisitor("a")).doesNotThrowAnyException();
    }

    @Test
    void newVisitorsAreLimitedForEveryoneTogether() {
        for (int i = 0; i < DemoLimits.VISITORS_PER_DAY; i++) limits.newVisitor("network " + i);
        assertThatThrownBy(() -> limits.newVisitor("another")).hasMessageContaining("busy");
    }

    @Test
    void oneVisitorCannotCallWithoutEnd() {
        for (int i = 0; i < DemoLimits.CALLS_PER_PERSON_AND_MINUTE; i++) limits.call("v", true, false);
        assertThatThrownBy(() -> limits.call("v", true, false)).hasMessageContaining("wait");
        assertThatCode(() -> limits.call("w", true, false)).doesNotThrowAnyException();
    }
}
