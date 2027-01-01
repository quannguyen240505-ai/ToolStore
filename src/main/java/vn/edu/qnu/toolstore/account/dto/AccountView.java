package vn.edu.qnu.toolstore.account.dto;

import java.time.Instant;
import org.salespointframework.useraccount.Role;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;

public record AccountView(UserAccountIdentifier id, String username, String fullName, String email, String phone,
        Role role, boolean enabled, Instant createdAt, boolean mustChangePassword) {
}
