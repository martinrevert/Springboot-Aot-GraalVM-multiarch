package ar.com.martinrevert.movienotifier.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

@Component
public class PollingStatusTracker {

    public static final String STATUS_IDLE = "IDLE";
    public static final String STATUS_OK = "OK";
    public static final String STATUS_ERROR = "ERROR";

    private final Clock clock;
    private final Instant startedAt;
    private final AtomicReference<PollingSnapshot> lastPoll = new AtomicReference<>(
        new PollingSnapshot(null, STATUS_IDLE, 0, 0, 0, 0L, null)
    );

    @Autowired
    public PollingStatusTracker(Clock clock) {
        this.clock = clock;
        this.startedAt = Instant.now(clock);
    }

    public PollingStatusTracker() {
        this(Clock.systemUTC());
    }

    public void recordSuccess(int checkedCount, int unseenCount, int notifiedCount, long durationMs) {
        lastPoll.set(new PollingSnapshot(
            Instant.now(clock),
            STATUS_OK,
            checkedCount,
            unseenCount,
            notifiedCount,
            Math.max(0L, durationMs),
            null
        ));
    }

    public void recordFailure(long durationMs, String errorMessage) {
        String truncated = errorMessage == null ? "Unknown error"
            : (errorMessage.length() > 300 ? errorMessage.substring(0, 300) : errorMessage);
        lastPoll.set(new PollingSnapshot(
            Instant.now(clock),
            STATUS_ERROR,
            0,
            0,
            0,
            Math.max(0L, durationMs),
            truncated
        ));
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public long getUptimeSeconds() {
        return Math.max(0L, Duration.between(startedAt, Instant.now(clock)).getSeconds());
    }

    public PollingSnapshot getSnapshot() {
        return lastPoll.get();
    }

    public record PollingSnapshot(
        Instant lastPollAt,
        String lastStatus,
        int lastCheckedCount,
        int lastUnseenCount,
        int lastNotifiedCount,
        long lastDurationMs,
        String lastError
    ) {
    }
}
