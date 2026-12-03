package ar.com.martinrevert.movienotifier.controller;

import ar.com.martinrevert.movienotifier.logging.LogBufferService;
import ar.com.martinrevert.movienotifier.logging.LogEntry;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;

@RestController
@RequestMapping("/api/logs")
public class LogsController {

    private final LogBufferService logBufferService;

    public LogsController(LogBufferService logBufferService) {
        this.logBufferService = logBufferService;
    }

    /**
     * Returns the most recent rotating log lines from the in-memory ring buffer.
     */
    @GetMapping("/recent")
    public ResponseEntity<List<LogEntry>> recentLogs(
        @RequestParam(name = "limit", defaultValue = "200") int limit
    ) {
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(logBufferService.getRecent(limit));
    }

    /**
     * Opens a Server-Sent Events stream for live rotating logs, configured to bypass Nginx/Cloudflare buffering.
     */
    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamLogs(
        @RequestHeader(value = "Last-Event-ID", required = false) String lastEventIdHeader,
        HttpServletResponse response
    ) {
        response.setHeader("X-Accel-Buffering", "no");
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-cache, no-transform");
        Long lastEventId = (lastEventIdHeader == null || lastEventIdHeader.isBlank())
            ? null
            : logBufferService.resolveLastEventSeq(lastEventIdHeader);
        return logBufferService.subscribe(lastEventId);
    }
}
