package vn.edu.qnu.toolstore.account.domain;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.salespointframework.useraccount.Role;

class AccountRolesTest {

    @Test
    void ownerInheritsManagerPermissionsOnly() {
        assertTrue(AccountRoles.allows(AccountRoles.OWNER, AccountRoles.OWNER));
        assertTrue(AccountRoles.allows(AccountRoles.OWNER, AccountRoles.MANAGER));
        assertFalse(AccountRoles.allows(AccountRoles.OWNER, AccountRoles.STAFF));
    }

    @Test
    void managerAndStaffHaveNoInheritedPermissions() {
        assertTrue(AccountRoles.allows(AccountRoles.MANAGER, AccountRoles.MANAGER));
        assertTrue(AccountRoles.allows(AccountRoles.STAFF, AccountRoles.STAFF));
        assertFalse(AccountRoles.allows(AccountRoles.MANAGER, AccountRoles.OWNER));
        assertFalse(AccountRoles.allows(AccountRoles.MANAGER, AccountRoles.STAFF));
        assertFalse(AccountRoles.allows(AccountRoles.STAFF, AccountRoles.MANAGER));
        assertFalse(AccountRoles.allows(AccountRoles.STAFF, Role.of("UNKNOWN")));
    }
}
