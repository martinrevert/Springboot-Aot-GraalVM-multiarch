package ar.com.martinrevert.movienotifier.logging;

import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

@Service
public class LogBufferService {

    static final int DEFAULT_BUFFER_SIZE = 400;
    static final int MAX_SSE_CLIENTS = 10;
    static final long DEFAULT_HEARTBEAT_MS = 20_000L;
    private static final int CLIENT_QUEUE_CAPACITY = 256;

    private volatile int maxBufferSize;
    private volatile int maxSseClients;
    private volatile long heartbeatMs;
    private final Deque<LogEntry> buffer;
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
    private final ReentrantLock clientsLock = new ReentrantLock();
    private final AtomicLong sequence = new AtomicLong(0);
    private final String bootId = UUID.randomUUID().toString().substring(0, 8);
    private final CopyOnWriteArrayList<SseClient> clients = new CopyOnWriteArrayList<>();

    @Autowired
    public LogBufferService(
        @Value("${movie.logs.buffer-size:400}") int maxBufferSize,
        @Value("${movie.logs.max-sse-clients:10}") int maxSseClients,
        @Value("${movie.logs.sse-heartbeat-ms:20000}") long heartbeatMs
    ) {
        this.maxBufferSize = Math.max(50, Math.min(maxBufferSize, 2000));
        this.maxSseClients = Math.max(1, Math.min(maxSseClients, 50));
        this.heartbeatMs = Math.max(1000L, heartbeatMs);
        this.buffer = new ArrayDeque<>(this.maxBufferSize);
    }

    public LogBufferService(int maxBufferSize) {
        this(maxBufferSize, MAX_SSE_CLIENTS, DEFAULT_HEARTBEAT_MS);
    }

    public LogBufferService(int maxBufferSize, int maxSseClients) {
        this(maxBufferSize, maxSseClients, DEFAULT_HEARTBEAT_MS);
    }

    /**
     * Appends a log line to the rotating in-memory ring buffer and enqueues it non-blockingly
     * for connected SSE clients so Logback appender threads never block on network I/O.
     */
    public LogEntry append(Instant timestamp, String level, String loggerName, String threadName, String message) {
        long seq = sequence.incrementAndGet();
        LogEntry entry = new LogEntry(
            seq,
            timestamp != null ? timestamp : Instant.now(),
            level != null ? level : "INFO",
            loggerName != null ? loggerName : "",
            threadName != null ? threadName : "",
            message != null ? message : ""
        );

        lock.writeLock().lock();
        try {
            while (buffer.size() >= maxBufferSize) {
                buffer.removeFirst();
            }
            buffer.addLast(entry);
        } finally {
            lock.writeLock().unlock();
        }

        enqueueToClients(entry);
        return entry;
    }

    /**
     * Returns up to {@code limit} most recent log entries in chronological order.
     */
    public List<LogEntry> getRecent(int limit) {
        int safeLimit = Math.max(1, Math.min(limit, maxBufferSize));
        lock.readLock().lock();
        try {
            int size = buffer.size();
            if (size == 0) {
                return List.of();
            }
            int skip = Math.max(0, size - safeLimit);
            List<LogEntry> result = new ArrayList<>(size - skip);
            int idx = 0;
            for (LogEntry entry : buffer) {
                if (idx++ >= skip) {
                    result.add(entry);
                }
            }
            return result;
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * Returns all buffered entries with sequence strictly greater than {@code afterSeq}.
     * If {@code afterSeq} is ahead of the current sequence (e.g., client reconnecting after a server restart),
     * falls back to returning the recent backlog so logs resume cleanly.
     */
    public List<LogEntry> getSince(long afterSeq) {
        if (afterSeq > sequence.get()) {
            return getRecent(maxBufferSize);
        }
        lock.readLock().lock();
        try {
            if (buffer.isEmpty()) {
                return List.of();
            }
            List<LogEntry> result = new ArrayList<>();
            for (LogEntry entry : buffer) {
                if (entry.seq() > afterSeq) {
                    result.add(entry);
                }
            }
            return result;
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * Parses an SSE {@code Last-Event-ID} header formatted as {@code <bootId>:<seq>} (or legacy
     * numeric {@code <seq>}). Returns {@code null} when the {@code bootId} belongs to a previous
     * backend process so the caller replays the current process's backlog from the start.
     */
    public Long resolveLastEventSeq(String header) {
        if (header == null || header.isBlank()) {
            return null;
        }
        String trimmed = header.trim();
        int sep = trimmed.indexOf(':');
        String seqPart = trimmed;
        if (sep >= 0) {
            if (!bootId.equals(trimmed.substring(0, sep))) {
                return null;
            }
            seqPart = trimmed.substring(sep + 1);
        }
        try {
            return Long.parseLong(seqPart);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    /**
     * Creates an SSE subscription backed by a dedicated per-client virtual-thread writer so all
     * writes (backlog replay, live events, and keep-alive heartbeats) are strictly single-threaded
     * per {@link SseEmitter} and completely decoupled from Logback appender threads.
     */
    public SseEmitter subscribe(Long lastEventId) {
        SseEmitter emitter = new SseEmitter(0L);
        SseClient client = new SseClient(emitter);

        emitter.onCompletion(() -> removeAndClose(client));
        emitter.onTimeout(() -> removeAndClose(client));
        emitter.onError(ex -> removeAndClose(client));

        // Register before taking the backlog snapshot so no entries appended during replay are lost.
        List<SseClient> evicted = new ArrayList<>();
        clientsLock.lock();
        try {
            while (clients.size() >= maxSseClients) {
                evicted.add(clients.removeFirst());
            }
            clients.add(client);
        } finally {
            clientsLock.unlock();
        }
        for (SseClient oldest : evicted) {
            oldest.close();
        }

        List<LogEntry> backlog = lastEventId != null ? getSince(lastEventId) : getRecent(maxBufferSize);

        Thread worker = Thread.ofVirtual()
            .name("sse-log-writer")
            .start(() -> runClientLoop(client, backlog));
        client.setWorker(worker);

        return emitter;
    }

    public int getActiveClientCount() {
        return clients.size();
    }

    /**
     * Applies updated runtime limits immediately, trimming the ring buffer and evicting excess
     * SSE clients if limits were reduced.
     */
    public void updateLimits(int maxBufferSize, int maxSseClients, long heartbeatMs) {
        int clampedBuffer = Math.clamp(maxBufferSize, 50, 2000);
        int clampedClients = Math.clamp(maxSseClients, 1, 50);
        long clampedHeartbeat = Math.clamp(heartbeatMs, 1000L, 120_000L);

        this.maxBufferSize = clampedBuffer;
        this.maxSseClients = clampedClients;
        this.heartbeatMs = clampedHeartbeat;

        lock.writeLock().lock();
        try {
            while (buffer.size() > clampedBuffer) {
                buffer.removeFirst();
            }
        } finally {
            lock.writeLock().unlock();
        }

        List<SseClient> evicted = new ArrayList<>();
        clientsLock.lock();
        try {
            while (clients.size() > clampedClients) {
                evicted.add(clients.removeFirst());
            }
        } finally {
            clientsLock.unlock();
        }
        for (SseClient oldest : evicted) {
            oldest.close();
        }
    }

    @PreDestroy
    void shutdown() {
        List<SseClient> snapshot;
        clientsLock.lock();
        try {
            snapshot = new ArrayList<>(clients);
            clients.clear();
        } finally {
            clientsLock.unlock();
        }
        for (SseClient client : snapshot) {
            client.close();
        }
    }

    private void enqueueToClients(LogEntry entry) {
        if (clients.isEmpty()) {
            return;
        }
        for (SseClient client : clients) {
            if (!client.offer(entry)) {
                removeAndClose(client);
            }
        }
    }

    private void runClientLoop(SseClient client, List<LogEntry> backlog) {
        SseEmitter emitter = client.emitter;
        long lastSentSeq = 0L;
        try {
            emitter.send(SseEmitter.event().comment("connected"));
            for (LogEntry entry : backlog) {
                if (client.isClosed()) {
                    return;
                }
                sendLogEvent(emitter, entry);
                lastSentSeq = entry.seq();
            }

            while (!client.isClosed()) {
                LogEntry next = client.queue.poll(heartbeatMs, TimeUnit.MILLISECONDS);
                if (client.isClosed()) {
                    return;
                }
                if (next == null) {
                    emitter.send(SseEmitter.event().comment("ping"));
                } else if (next.seq() > lastSentSeq) {
                    sendLogEvent(emitter, next);
                    lastSentSeq = next.seq();
                }
            }
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        } catch (IOException | IllegalStateException ignored) {
            // Client disconnected or emitter already completed
        } finally {
            removeAndClose(client);
        }
    }

    private void removeAndClose(SseClient client) {
        clientsLock.lock();
        try {
            clients.remove(client);
        } finally {
            clientsLock.unlock();
        }
        client.close();
    }

    private void sendLogEvent(SseEmitter emitter, LogEntry entry) throws IOException {
        emitter.send(
            SseEmitter.event()
                .id(bootId + ":" + entry.seq())
                .name("log")
                .data(entry, MediaType.APPLICATION_JSON)
        );
    }

    private static final class SseClient {
        final SseEmitter emitter;
        final BlockingQueue<LogEntry> queue = new LinkedBlockingQueue<>(CLIENT_QUEUE_CAPACITY);
        private final AtomicBoolean closed = new AtomicBoolean(false);
        private volatile Thread worker;

        SseClient(SseEmitter emitter) {
            this.emitter = emitter;
        }

        void setWorker(Thread worker) {
            this.worker = worker;
            if (closed.get()) {
                worker.interrupt();
            }
        }

        boolean offer(LogEntry entry) {
            return !closed.get() && queue.offer(entry);
        }

        boolean isClosed() {
            return closed.get();
        }

        void close() {
            if (!closed.compareAndSet(false, true)) {
                return;
            }
            Thread t = worker;
            if (t != null && t != Thread.currentThread()) {
                t.interrupt();
            }
            try {
                emitter.complete();
            } catch (RuntimeException ignored) {
                // Best effort completion
            }
        }
    }
}
