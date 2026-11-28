package com.commercesaas.tenancy;

import java.sql.SQLException;
import java.util.Map;

import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.transaction.TransactionException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = TenancyController.class)
class TenancyErrorAdvice {
    @ExceptionHandler(TenancyFailure.class)
    ResponseEntity<Map<String, String>> domainFailure(TenancyFailure failure) {
        return error(failure.status, failure.code);
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, HttpMediaTypeNotSupportedException.class})
    ResponseEntity<Map<String, String>> invalidBody() {
        return domainFailure(TenancyFailure.badRequest());
    }

    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    ResponseEntity<Map<String, String>> databaseFailure(RuntimeException failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql && sql.getSQLState() != null) {
                return switch (sql.getSQLState()) {
                    case "P2001" -> domainFailure(TenancyFailure.notFound());
                    case "P2002" -> domainFailure(TenancyFailure.forbidden());
                    case "P2003" -> domainFailure(TenancyFailure.conflict("LAST_ADMIN"));
                    case "P2004" -> domainFailure(TenancyFailure.conflict("TARGET_NOT_ELIGIBLE"));
                    default -> error(HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE");
                };
            }
        }
        return error(HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE");
    }

    private static ResponseEntity<Map<String, String>> error(HttpStatus status, String code) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(Map.of("code", code));
    }
}
