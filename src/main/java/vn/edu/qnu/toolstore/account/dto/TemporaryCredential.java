package vn.edu.qnu.toolstore.account.dto;

import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;

public record TemporaryCredential(UserAccountIdentifier accountId, String temporaryPassword) {

    @Override
    public String toString() {
        return "TemporaryCredential[redacted]";
    }
}
