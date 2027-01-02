package vn.edu.qnu.toolstore.cart.service;

import static org.junit.jupiter.api.Assertions.*;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;
import vn.edu.qnu.toolstore.cart.domain.CartLine;
import vn.edu.qnu.toolstore.cart.domain.StaffCart;
import vn.edu.qnu.toolstore.cart.support.CatalogInventoryFixture;
import vn.edu.qnu.toolstore.product.ProductSnapshot;
import vn.edu.qnu.toolstore.product.ProductStatus;

class CartInspectionContractTest {

    private static final Instant AS_OF = Instant.parse("2026-12-31T17:00:00Z");
    private final CatalogInventoryFixture source = new CatalogInventoryFixture();
    private final CartInspection inspection = new CartInspection(source, source);
    private final StaffCart cart = new StaffCart(UserAccountIdentifier.of("staff"));

    @Test
    void emptyCartIsNotEligibleAndDoesNotReadStock() {
        var view = inspection.inspect(cart, AS_OF, Map.of());
        assertEquals(0, view.totalVnd());
        assertFalse(view.eligible());
        assertTrue(source.calls.isEmpty());
    }

    @Test
    void aggregatesPriceAndStockIssuesWithoutChangingSavedCart() {
        var first = add("a", 2, 100, 150, ProductStatus.INACTIVE, 0);
        var second = add("b", 3, 100, 200, ProductStatus.ACTIVE, 1);
        var view = inspection.inspect(cart, AS_OF, Map.of());
        assertEquals(900, view.totalVnd());
        assertFalse(view.eligible());
        assertEquals(2, view.lines().size());
        var a = view.lines().stream().filter(line -> line.productId().equals(first)).findFirst().orElseThrow();
        var b = view.lines().stream().filter(line -> line.productId().equals(second)).findFirst().orElseThrow();
        assertTrue(a.priceChanged());
        assertTrue(b.priceChanged());
        assertEquals(List.of(CartLineView.Issue.NOT_FOR_SALE, CartLineView.Issue.OUT_OF_STOCK), a.issues());
        assertEquals(List.of(CartLineView.Issue.INSUFFICIENT_STOCK), b.issues());
        assertEquals(2, cart.getVersion());
        assertTrue(cart.lines().stream().allMatch(line -> line.getLastSeenUnitPriceVnd() == 100));
    }

    @Test
    void validOpenSnapshotUsesHeldPriceAndStillChecksStock() {
        var pid = add("a", 2, 100, 150, ProductStatus.ACTIVE, 2);
        var view = inspection.inspect(cart, AS_OF, Map.of(pid, 100L));
        assertEquals(200, view.totalVnd());
        assertTrue(view.eligible());
        assertFalse(view.lines().getFirst().priceChanged());
        assertEquals(1, cart.getVersion());
    }

    @Test
    void incompleteHeldPriceSnapshotIsRejectedBeforeLookup() {
        add("a", 2, 100, 150, ProductStatus.ACTIVE, 2);
        add("b", 2, 100, 150, ProductStatus.ACTIVE, 2);
        assertThrows(IllegalArgumentException.class, () ->
                inspection.inspect(cart, AS_OF, Map.of(ProductIdentifier.of("a"), 100L)));
        assertTrue(source.calls.isEmpty());
    }

    @Test
    void missingInventoryIsNotPresentedAsZeroStock() {
        var pid = add("a", 1, 100, 150, ProductStatus.ACTIVE, 2);
        source.quantities.remove(pid);
        assertThrows(IllegalStateException.class, () -> inspection.inspect(cart, AS_OF, Map.of()));
        assertEquals(1, cart.getVersion());
        assertEquals(1, cart.lines().size());
    }

    @Test
    void totalOverflowFailsInsteadOfReturningInvalidMoney() {
        add("a", 1, 1, Long.MAX_VALUE, ProductStatus.ACTIVE, 1);
        add("b", 1, 1, 1, ProductStatus.ACTIVE, 1);
        assertThrows(ArithmeticException.class, () -> inspection.inspect(cart, AS_OF, Map.of()));
        assertEquals(2, cart.lines().size());
    }

    private ProductIdentifier add(String id, int qty, long oldPrice, long price, ProductStatus state, int stock) {
        var pid = ProductIdentifier.of(id);
        cart.put(new CartLine(pid, "SKU-" + id, qty, oldPrice));
        source.products.put(pid, new ProductSnapshot(pid, "SKU-" + id, "Dụng cụ " + id, state, price, AS_OF));
        source.quantities.put(pid, stock);
        return pid;
    }
}
