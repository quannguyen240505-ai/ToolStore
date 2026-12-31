package vn.edu.qnu.toolstore.account;

import java.util.List;
import java.util.Optional;
import org.salespointframework.useraccount.Role;
import org.salespointframework.useraccount.UserAccount;

final class AccountRoles {

    static final Role OWNER = Role.of("OWNER");
    static final Role MANAGER = Role.of("MANAGER");
    static final Role STAFF = Role.of("STAFF");

    private AccountRoles() {
    }

    static Optional<Role> businessRole(UserAccount account) {
        var roles = account.getRoles().toList();
        if (roles.size() == 1 && List.of(OWNER, MANAGER, STAFF).contains(roles.getFirst())) {
            return Optional.of(roles.getFirst());
        }
        return Optional.empty();
    }

    static boolean allows(Role actual, Role required) {
        return actual.equals(required) || OWNER.equals(actual) && MANAGER.equals(required);
    }
}
