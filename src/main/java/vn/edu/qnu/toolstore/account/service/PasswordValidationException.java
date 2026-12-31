package vn.edu.qnu.toolstore.account.service;

public class PasswordValidationException extends RuntimeException {

    private final String field;

    PasswordValidationException(String field, String message) {
        super(message);
        this.field = field;
    }

    public String field() {
        return field;
    }
}
