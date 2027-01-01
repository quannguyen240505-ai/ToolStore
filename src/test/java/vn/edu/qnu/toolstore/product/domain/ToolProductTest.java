package vn.edu.qnu.toolstore.product.domain;

import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.salespointframework.catalog.Product.ProductIdentifier;
import vn.edu.qnu.toolstore.product.ProductSnapshot;
import vn.edu.qnu.toolstore.product.ProductStatus;

import static org.junit.jupiter.api.Assertions.*;

class ToolProductTest {

    @Test
    void createsProductAndPreservesSkuPriceAndStatusOnInfoUpdate() {
        var product = new ToolProduct("SP-002", "Kìm điện 8 inch", 120_000L, "Kìm", "Cái",
                "Kẹp và cắt dây điện", "img-1.png", null, null, "8 inch",
                Map.of("Vật liệu", "Thép Cr-V"), ProductStatus.ACTIVE);

        assertEquals("SP-002", product.getSku());
        assertEquals(120_000L, product.initialPriceVnd());
        assertTrue(product.isActive());
        assertEquals("Thép Cr-V", product.getSpecifications().get("Vật liệu"));

        product.updateInfo("Kìm điện cách điện", "Kìm", "Cái", "Cắt dây điện", null,
                "Stanley", "Tay cầm bọc cao su", "8 inch", Map.of("Cách điện", "1000V"));
        assertEquals("SP-002", product.getSku());
        assertEquals(120_000L, product.initialPriceVnd());
        assertEquals("img-1.png", product.getImagePath());
        assertEquals(ProductStatus.ACTIVE, product.getStatus());
        assertEquals(Map.of("Cách điện", "1000V"), product.getSpecifications());

        product.changeStatus(ProductStatus.INACTIVE);
        assertFalse(product.isActive());
        assertEquals(ProductStatus.INACTIVE, product.getStatus());
    }

    @Test
    void rejectsInvalidInitialPriceAndSnapshotInvariants() {
        assertThrows(IllegalArgumentException.class, () -> new ToolProduct("SP-001", "Búa", 0L,
                "Búa", "Cái", "Đóng đinh", "a.png", null, null, null, Map.of(), ProductStatus.ACTIVE));
        assertThrows(IllegalArgumentException.class, () -> new ProductSnapshot(ProductIdentifier.of("p-1"),
                "SP-001", "Búa", ProductStatus.ACTIVE, -1L, Instant.now()));
    }
}
