package com.mabini.parking.config;

import com.mabini.parking.common.AppTime;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * Every class that needs "the current time" injects this Clock instead of calling LocalDateTime.now().
 * It is always the computer's clock. To test a later date, change the date on the test computer.
 */
@Configuration
public class ClockConfig {

    @Bean
    public Clock clock() {
        return Clock.system(AppTime.ZONE);
    }
}
