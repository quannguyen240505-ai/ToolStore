package vn.edu.qnu.toolstore.sale.service;

import static org.junit.jupiter.api.Assertions.*;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.salespointframework.catalog.Product.ProductIdentifier;
import vn.edu.qnu.toolstore.cart.support.CatalogInventoryFixture;
import vn.edu.qnu.toolstore.product.ProductSnapshot;
import vn.edu.qnu.toolstore.product.ProductStatus;
import vn.edu.qnu.toolstore.sale.domain.CheckoutLine;

class SaleStockGuardTest {

    private static final Instant CONFIRMED = Instant.parse("2026-12-31T16:59:59Z");
    private final CatalogInventoryFixture source = new CatalogInventoryFixture();
    private final SaleStockGuard guard = new SaleStockGuard(source, source);

    @Test
    void locksAllProductsBeforeInventoryInCanonicalOrder() {
        var b = line("b", 2, 100, ProductStatus.ACTIVE, 2);
        var a = line("a", 1, 200, ProductStatus.ACTIVE, 3);
        var result = guard.lockAndValidate(List.of(b, a), CONFIRMED);
        assertEquals(List.of(a.getProductId(), b.getProductId()), source.lockedProducts);
        assertEquals(source.lockedProducts, source.lockedInventory);
        assertEquals(List.of("lock-products", "read-product", "read-product", "lock-inventory"), source.calls);
        assertEquals(200, result.getFirst().unitPriceVnd());
        assertEquals(2, source.quantities.get(b.getProductId()));
    }

    @Test
    void rejectsDuplicateAndEmptyBeforeLocks() {
        var a = line("a", 1, 100, ProductStatus.ACTIVE, 1);
        assertThrows(IllegalArgumentException.class, () -> guard.lockAndValidate(List.of(), CONFIRMED));
        assertThrows(IllegalArgumentException.class, () -> guard.lockAndValidate(List.of(a, a), CONFIRMED));
        assertTrue(source.calls.isEmpty());
    }

    @Test
    void stoppedProductFailsBeforeInventoryLock() {
        var a = line("a", 1, 100, ProductStatus.INACTIVE, 1);
        assertThrows(IllegalStateException.class, () -> guard.lockAndValidate(List.of(a), CONFIRMED));
        assertFalse(source.calls.contains("lock-inventory"));
    }

    @Test
    void heldPriceMustMatchHistoricalResolver() {
        var a = line("a", 1, 100, ProductStatus.ACTIVE, 1);
        var changed = new CheckoutLine(a.getProductId(), a.getSku(), 1, 101);
        assertThrows(IllegalStateException.class, () -> guard.lockAndValidate(List.of(changed), CONFIRMED));
        assertFalse(source.calls.contains("lock-inventory"));
    }

    @Test
    void insufficientLockedStockRejectsEvenIfPreviousReadWasEnough() {
        var a = line("a", 2, 100, ProductStatus.ACTIVE, 2);
        source.lockedOverride = Map.of(a.getProductId(), 1);
        assertThrows(IllegalStateException.class, () -> guard.lockAndValidate(List.of(a), CONFIRMED));
        assertTrue(source.calls.contains("lock-inventory"));
        assertEquals(2, source.quantities.get(a.getProductId()));
    }

    @Test
    void missingOrNegativeLockedQuantityIsRejected() {
        var a = line("a", 1, 100, ProductStatus.ACTIVE, 2);
        source.lockedOverride = Map.of();
        assertThrows(IllegalStateException.class, () -> guard.lockAndValidate(List.of(a), CONFIRMED));
        source.lockedOverride = Map.of(a.getProductId(), -1);
        assertThrows(IllegalStateException.class, () -> guard.lockAndValidate(List.of(a), CONFIRMED));
    }

    private CheckoutLine line(String id, int qty, long price, ProductStatus status, int stock) {
        var pid = ProductIdentifier.of(id);
        var sku = "SKU-" + id;
        source.products.put(pid, new ProductSnapshot(pid, sku, "Dụng cụ " + id, status, price, CONFIRMED));
        source.quantities.put(pid, stock);
        return new CheckoutLine(pid, sku, qty, price);
    }
}
