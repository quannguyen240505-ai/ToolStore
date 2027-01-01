package vn.edu.qnu.toolstore.support;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TestDatabaseGuardTest {

    @Test
    void acceptsLocalAndCiTestDatabase() {
        assertDoesNotThrow(() -> TestDatabaseGuard.requireTestSettings(
                "jdbc:mysql://localhost:3306/toolstore_test", "toolstore_test"));
        assertDoesNotThrow(() -> TestDatabaseGuard.requireTestSettings(
                "jdbc:mysql://127.0.0.1:33306/toolstore_test", "toolstore_test"));
    }

    @Test
    void rejectsDevelopmentDatabaseAndOtherAccounts() {
        assertThrows(IllegalStateException.class, () -> TestDatabaseGuard.requireTestSettings(
                "jdbc:mysql://localhost:3306/toolstore_dev", "toolstore_test"));
        assertThrows(IllegalStateException.class, () -> TestDatabaseGuard.requireTestSettings(
                "jdbc:mysql://localhost:3306/toolstore_test", "root"));
        assertThrows(IllegalStateException.class, () -> TestDatabaseGuard.requireTestSettings(
                "jdbc:mysql://remote.example:3306/toolstore_test", "toolstore_test"));
        assertThrows(IllegalStateException.class, () -> TestDatabaseGuard.requireTestSettings(null, null));
    }
}
