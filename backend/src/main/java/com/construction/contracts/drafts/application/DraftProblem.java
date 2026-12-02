package com.construction.contracts.drafts.application;

public final class DraftProblem extends RuntimeException {
    private final int status;
    private final String code;

    public DraftProblem(int status, String code, String detail) {
        super(detail);
        this.status = status;
        this.code = code;
    }

    public int status() { return status; }
    public String code() { return code; }
}
