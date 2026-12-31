package vn.edu.qnu.toolstore.inventory.service;

import static org.junit.jupiter.api.Assertions.*;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.salespointframework.catalog.Product.ProductIdentifier;
import vn.edu.qnu.toolstore.inventory.domain.InventoryMetadata;
import vn.edu.qnu.toolstore.inventory.domain.StockStatus;

class StockViewMapperTest {
    private final LocalDateTime now = LocalDateTime.of(2026, 12, 31, 10, 0);
    private final InventoryMetadata metadata = new InventoryMetadata(ProductIdentifier.of("test-product"), now);

    @Test void managementProjectionIncludesMetadata() {
        var view = StockViewMapper.map("SKU-001", "Hammer", 6, metadata, true);
        assertAll(() -> assertEquals("SKU-001", view.sku()),
                () -> assertEquals("Hammer", view.name()),
                () -> assertEquals(6, view.quantity()),
                () -> assertEquals(StockStatus.NORMAL, view.status()),
                () -> assertEquals(Integer.valueOf(5), view.threshold()),
                () -> assertEquals(now, view.updatedAt()));
    }
    @Test void staffProjectionOmitsMetadataButRetainsStatus() {
        var view = StockViewMapper.map("SKU-001", "Hammer", 5, metadata, false);
        assertAll(() -> assertEquals(5, view.quantity()),
                () -> assertEquals(StockStatus.LOW, view.status()),
                () -> assertNull(view.threshold()), () -> assertNull(view.updatedAt()));
    }
    @Test void zeroStockIsOutOfStock() {
        assertEquals(StockStatus.OUT_OF_STOCK, StockViewMapper.map("SKU-001", "Hammer", 0, metadata, false).status());
    }
    @Test void negativeStockIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> StockViewMapper.map("SKU-001", "Hammer", -1, metadata, true));
    }
    @Test void missingMetadataIsNotTreatedAsZeroStock() {
        assertThrows(NullPointerException.class, () -> StockViewMapper.map("SKU-001", "Hammer", 0, null, true));
    }
}
