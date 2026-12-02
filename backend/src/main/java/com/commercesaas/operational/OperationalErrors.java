package com.commercesaas.operational;

import java.sql.SQLException;
import java.util.Map;

import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = OperationalController.class)
class OperationalErrors {
    static final class InvalidRequest extends RuntimeException {}

    @ExceptionHandler(InvalidRequest.class)
    ResponseEntity<Map<String, String>> badRequest() {
        return error(HttpStatus.BAD_REQUEST, "INVALID_REQUEST");
    }

    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    ResponseEntity<Map<String, String>> databaseFailure(RuntimeException failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql && sql.getSQLState() != null) {
                return switch (sql.getSQLState()) {
                    case "22023" -> badRequest();
                    case "P2001" -> error(HttpStatus.NOT_FOUND, "NOT_FOUND");
                    case "P2002" -> error(HttpStatus.FORBIDDEN, "FORBIDDEN");
                    case "P2004" -> error(HttpStatus.CONFLICT, "TARGET_NOT_ELIGIBLE");
                    case "P2010" -> error(HttpStatus.UNAUTHORIZED, "SESSION_REQUIRED");
                    case "P2011" -> error(HttpStatus.PRECONDITION_REQUIRED, "PRECONDITION_REQUIRED");
                    case "P2012" -> error(HttpStatus.PRECONDITION_FAILED, "PRECONDITION_FAILED");
                    case "P2013" -> error(HttpStatus.CONFLICT, "ASSIGNMENT_ABSENT");
                    default -> unavailable();
                };
            }
        }
        return unavailable();
    }

    private static ResponseEntity<Map<String, String>> unavailable() {
        return error(HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE");
    }

    private static ResponseEntity<Map<String, String>> error(HttpStatus status, String code) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(Map.of("code", code));
    }
}