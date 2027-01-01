package vn.edu.qnu.toolstore.account.service;

public final class AccountStateException extends RuntimeException {

    private final boolean targetMissing;

    AccountStateException(String message, boolean targetMissing) {
        super(message);
        this.targetMissing = targetMissing;
    }

    public boolean targetMissing() {
        return targetMissing;
    }
}
