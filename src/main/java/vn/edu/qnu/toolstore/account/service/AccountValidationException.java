package vn.edu.qnu.toolstore.account.service;

import java.util.Map;

/** Field-specific errors safe to render in an ACC form. */
public final class AccountValidationException extends RuntimeException {

    private final Map<String, String> errors;

    AccountValidationException(Map<String, String> errors) {
        super("Thông tin tài khoản chưa hợp lệ.");
        this.errors = Map.copyOf(errors);
    }

    public Map<String, String> errors() {
        return errors;
    }
}
