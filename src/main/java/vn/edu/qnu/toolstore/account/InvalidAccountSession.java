package vn.edu.qnu.toolstore.account;

import org.springframework.security.authentication.InsufficientAuthenticationException;

class InvalidAccountSession extends InsufficientAuthenticationException {

    InvalidAccountSession() {
        super("Account session is no longer valid");
    }
}
