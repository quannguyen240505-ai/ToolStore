package vn.edu.qnu.toolstore.inventory.service;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.context.annotation.Import;
import vn.edu.qnu.toolstore.support.TestDatabaseGuard;

@Import(TestDatabaseGuard.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@ActiveProfiles("test")
class InventoryStockReaderIT {
    @Autowired InventoryStockReader reader;

    @Test void missingStockDoesNotBecomeZeroOrFalse() {
        var id = ProductIdentifier.of(java.util.UUID.randomUUID().toString());
        assertThrows(IllegalStateException.class, () -> reader.read(id, "missing", "missing", false));
        assertThrows(IllegalStateException.class, () -> reader.hasStock(id, 1));
    }

    @Test void invalidRequestIsRejected() {
        var id = ProductIdentifier.of(java.util.UUID.randomUUID().toString());
        assertThrows(IllegalArgumentException.class, () -> reader.hasStock(id, 0));
        assertThrows(IllegalArgumentException.class, () -> reader.hasStock(id, -1));
    }
}
