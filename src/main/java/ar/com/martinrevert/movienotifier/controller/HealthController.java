package ar.com.martinrevert.movienotifier.controller;

import ar.com.martinrevert.movienotifier.dto.HealthResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class HealthController {

    /**
     * Lightweight health probe endpoint for Docker / Portainer health checks without Actuator overhead.
     *
     * @return {@code 200 OK} with {@code {"status":"UP"}}
     */
    @GetMapping("/health")
    public ResponseEntity<HealthResponse> health() {
        return ResponseEntity.ok(new HealthResponse("UP"));
    }
}
