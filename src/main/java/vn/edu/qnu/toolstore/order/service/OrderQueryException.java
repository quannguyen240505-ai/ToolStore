package vn.edu.qnu.toolstore.order.service;

public final class OrderQueryException extends RuntimeException {
    public enum Reason {
        INVALID_PAGE,
        INVALID_CODE,
        NOT_FOUND,
        RATE_LIMIT
    }

    private final Reason reason;

    OrderQueryException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
