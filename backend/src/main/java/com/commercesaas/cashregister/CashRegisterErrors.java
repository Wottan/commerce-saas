package com.commercesaas.cashregister;

import java.sql.SQLException;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = CashRegisterController.class)
class CashRegisterErrors {
    private static final Logger SECURITY = LoggerFactory.getLogger("commerce.security");

    @ExceptionHandler(CashRegisterInputs.InvalidRequest.class)
    ResponseEntity<Map<String, String>> invalid() {
        return error(400, "INVALID_REQUEST");
    }

    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    ResponseEntity<Map<String, String>> database(RuntimeException failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql && sql.getSQLState() != null) {
                return switch (sql.getSQLState()) {
                    case "22023", "P2021" -> invalid();
                    case "P2001" -> denied(404, "NOT_FOUND");
                    case "P2002" -> denied(403, "FORBIDDEN");
                    case "P2010" -> denied(401, "SESSION_REQUIRED");
                    case "P2022" -> error(409, "CASH_REGISTER_CODE_UNAVAILABLE");
                    case "P2023" -> error(412, "PRECONDITION_FAILED");
                    case "P2024" -> error(415, "UNSUPPORTED_MEDIA_TYPE");
                    case "P2025" -> error(428, "PRECONDITION_REQUIRED");
                    case "P2026" -> error(409, "CASH_REGISTER_RETIRED");
                    case "P2027" -> error(409, "CASH_REGISTER_RETIRE_REASON_MISMATCH");
                    case "P2028" -> error(409, "CASH_REGISTER_HAS_AUTHORIZED_TERMINALS");
                    default -> error(503, "SERVICE_UNAVAILABLE");
                };
            }
        }
        return error(503, "SERVICE_UNAVAILABLE");
    }

    private static ResponseEntity<Map<String, String>> denied(int status, String code) {
        SECURITY.info("Cash register access denied: {}", code);
        return error(status, code);
    }

    private static ResponseEntity<Map<String, String>> error(int status, String code) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(Map.of("code", code));
    }
}
