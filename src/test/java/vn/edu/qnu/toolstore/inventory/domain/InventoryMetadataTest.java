package vn.edu.qnu.toolstore.inventory.domain;

import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.salespointframework.catalog.Product.ProductIdentifier;
import vn.edu.qnu.toolstore.inventory.StockStatus;
import static org.junit.jupiter.api.Assertions.*;

class InventoryMetadataTest {

    private final LocalDateTime initialTime = LocalDateTime.of(2026, 12, 29, 9, 0);
    private final InventoryMetadata metadata = new InventoryMetadata(
            ProductIdentifier.of("fixture-product"), initialTime);

    @Test
    void newMetadataHasDefaultThresholdAndUsesExternalQuantity() {
        assertEquals(5, metadata.getThreshold());
        assertEquals(initialTime, metadata.getUpdatedAt());
        assertEquals(StockStatus.OUT_OF_STOCK, metadata.assess(0));
        assertEquals(StockStatus.LOW, metadata.assess(5));
        assertEquals(StockStatus.NORMAL, metadata.assess(6));
    }

    @Test
    void zeroThresholdOnlyFlagsOutOfStockAndInvalidThresholdIsRejected() {
        metadata.changeThreshold(0);
        assertEquals(StockStatus.NORMAL, metadata.assess(1));
        assertEquals(StockStatus.OUT_OF_STOCK, metadata.assess(0));
        assertThrows(IllegalArgumentException.class, () -> metadata.changeThreshold(-1));
        assertEquals(0, metadata.getThreshold());
        assertThrows(IllegalArgumentException.class, () -> metadata.assess(-1));
    }

    @Test
    void updateTimeDoesNotAlterThreshold() {
        metadata.changeThreshold(8);
        metadata.markUpdated(initialTime.plusMinutes(2));
        assertEquals(8, metadata.getThreshold());
        assertEquals(initialTime.plusMinutes(2), metadata.getUpdatedAt());
    }
}
