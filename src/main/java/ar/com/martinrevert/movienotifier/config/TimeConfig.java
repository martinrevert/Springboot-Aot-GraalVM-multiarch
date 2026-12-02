package ar.com.martinrevert.movienotifier.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
public class TimeConfig {

    /**
     * Provides the UTC system clock used for timestamps and look-back windows.
     *
     * @return UTC clock instance
     */
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
