package com.commercesaas.bootstrap.api;

import com.commercesaas.bootstrap.application.Readiness;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(value = "/api/health", produces = MediaType.APPLICATION_JSON_VALUE)
class HealthController {

    private final Readiness readiness;

    HealthController(Readiness readiness) {
        this.readiness = readiness;
    }

    @GetMapping
    ResponseEntity<HealthResponse> readiness() {
        if (readiness.isReady()) {
            return response(HttpStatus.OK, Status.UP);
        }
        return response(HttpStatus.SERVICE_UNAVAILABLE, Status.DOWN);
    }

    @GetMapping("/live")
    ResponseEntity<HealthResponse> liveness() {
        return response(HttpStatus.OK, Status.UP);
    }

    private static ResponseEntity<HealthResponse> response(HttpStatus code, Status status) {
        return ResponseEntity.status(code)
                .cacheControl(CacheControl.noStore())
                .body(new HealthResponse(status));
    }

    record HealthResponse(Status status) {}

    enum Status {
        UP, DOWN
    }
}
