package com.commercesaas.tenancy;

import org.springframework.http.HttpStatus;

final class TenancyFailure extends RuntimeException {
    final HttpStatus status;
    final String code;

    private TenancyFailure(HttpStatus status, String code) {
        super(code);
        this.status = status;
        this.code = code;
    }

    static TenancyFailure badRequest() {
        return new TenancyFailure(HttpStatus.BAD_REQUEST, "INVALID_REQUEST");
    }

    static TenancyFailure notFound() {
        return new TenancyFailure(HttpStatus.NOT_FOUND, "NOT_FOUND");
    }

    static TenancyFailure forbidden() {
        return new TenancyFailure(HttpStatus.FORBIDDEN, "FORBIDDEN");
    }

    static TenancyFailure conflict(String code) {
        return new TenancyFailure(HttpStatus.CONFLICT, code);
    }
}
