package vn.edu.qnu.toolstore.account.security;

import org.springframework.security.authentication.InsufficientAuthenticationException;

public class InvalidAccountSession extends InsufficientAuthenticationException {

    public InvalidAccountSession() {
        super("Account session is no longer valid");
    }
}
