package com.commercesaas.pos;

final class PosProblem extends RuntimeException {
    private final int status;
    private final String code;

    PosProblem(int status, String code) {
        super(code);
        this.status = status;
        this.code = code;
    }

    int status() {
        return status;
    }

    String code() {
        return code;
    }

    static PosProblem invalid() {
        return new PosProblem(400, "BAD_REQUEST");
    }
}
