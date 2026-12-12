package com.mabini.parking.demo;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.LocalDateTime;

/** The server's current time, so the screens show the same time as the rules. */
@RestController
@RequestMapping("/api/time")
public class TimeController {

    public record ServerTime(LocalDateTime now) {
    }

    private final Clock clock;

    public TimeController(Clock clock) {
        this.clock = clock;
    }

    @GetMapping
    public ServerTime now() {
        return new ServerTime(LocalDateTime.now(clock));
    }
}
