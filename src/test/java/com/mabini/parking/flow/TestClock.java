package com.mabini.parking.flow;

import com.mabini.parking.common.AppTime;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

/** A clock the tests move forward on purpose. Only tests use it; the real server always uses the computer's clock. */
public class TestClock extends Clock {

    private final Clock base = Clock.system(AppTime.ZONE);
    private Duration offset = Duration.ZERO;

    public void advance(int minutes) {
        offset = offset.plusMinutes(minutes);
    }

    /** Back to the real time. Tests that move the clock call this when they finish. */
    public void reset() {
        offset = Duration.ZERO;
    }

    @Override
    public ZoneId getZone() {
        return base.getZone();
    }

    @Override
    public Clock withZone(ZoneId zone) {
        return this;
    }

    @Override
    public Instant instant() {
        return base.instant().plus(offset);
    }
}
