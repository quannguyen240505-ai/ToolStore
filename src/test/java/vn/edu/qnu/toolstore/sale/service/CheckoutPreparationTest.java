package vn.edu.qnu.toolstore.sale.service;

import static org.junit.jupiter.api.Assertions.*;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.salespointframework.catalog.Product.ProductIdentifier;
import vn.edu.qnu.toolstore.cart.service.CartLineView;
import vn.edu.qnu.toolstore.cart.service.CartView;

class CheckoutPreparationTest {
    private final UUID cart = UUID.randomUUID();
    private final ProductIdentifier a = ProductIdentifier.of("a");
    private final ProductIdentifier b = ProductIdentifier.of("b");

    @Test void equalTotalDoesNotAuthorizeChangedIndividualPrices() {
        var previous = view(100, 200);
        assertFalse(CheckoutService.sameItems(previous, view(125, 175)));
        assertTrue(CheckoutService.sameItems(previous, view(100, 200)));
    }

    @Test void ineligibleOrChangedVersionDoesNotAuthorizeSnapshot() {
        var previous = view(100, 200);
        assertFalse(CheckoutService.sameItems(previous, new CartView(cart, 2, Instant.EPOCH,
                previous.lines(), 300, true)));
        assertFalse(CheckoutService.sameItems(previous, new CartView(cart, 1, Instant.EPOCH,
                previous.lines(), 300, false)));
    }

    private CartView view(long priceA, long priceB) {
        return new CartView(cart, 1, Instant.EPOCH, List.of(
                new CartLineView(a, "A", "Dụng cụ A", 1, 100, priceA, 2, List.of()),
                new CartLineView(b, "B", "Dụng cụ B", 1, 200, priceB, 2, List.of())),
                priceA + priceB, true);
    }
}
