package com.commercesaas.pos;

import java.sql.SQLException;
import java.util.Map;

import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = PosController.class)
class PosErrors {
    @ExceptionHandler(PosProblem.class)
    ResponseEntity<Map<String, String>> problem(PosProblem failure) {
        return response(failure.status(), failure.code());
    }

    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    ResponseEntity<Map<String, String>> database(RuntimeException failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql && sql.getSQLState() != null) {
                return switch (sql.getSQLState()) {
                    case "P2081", "P2010" -> response(401, "SESSION_REQUIRED");
                    case "P2083", "P2002" -> response(403, "FORBIDDEN");
                    case "P2084", "P2001" -> response(404, "NOT_FOUND");
                    case "P2085" -> response(409, "POS_INSTALLATION_UNAVAILABLE");
                    case "P2086" -> response(409, "POS_PROOF_INVALID");
                    case "P2087" -> response(409, "POS_CONFLICT");
                    case "P2089" -> response(429, "RATE_LIMITED");
                    case "P2080", "22023", "22P02" -> response(400, "BAD_REQUEST");
                    default -> response(503, "SERVICE_UNAVAILABLE");
                };
            }
        }
        return response(503, "SERVICE_UNAVAILABLE");
    }

    private static ResponseEntity<Map<String, String>> response(int status, String code) {
        var response = ResponseEntity.status(status).cacheControl(CacheControl.noStore());
        if (status == 429) {
            response.header(HttpHeaders.RETRY_AFTER, "60");
        }
        return response.body(Map.of("code", code));
    }
}
