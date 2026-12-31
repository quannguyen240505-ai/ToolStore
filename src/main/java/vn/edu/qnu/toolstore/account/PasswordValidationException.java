package vn.edu.qnu.toolstore.account;

class PasswordValidationException extends RuntimeException {

    private final String field;

    PasswordValidationException(String field, String message) {
        super(message);
        this.field = field;
    }

    String field() {
        return field;
    }
}
