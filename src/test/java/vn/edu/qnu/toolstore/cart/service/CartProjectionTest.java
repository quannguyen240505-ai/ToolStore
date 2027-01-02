package vn.edu.qnu.toolstore.cart.service;

import org.javamoney.moneta.Money;
import org.junit.jupiter.api.Test;
import org.salespointframework.catalog.Product;
import vn.edu.qnu.toolstore.cart.domain.CartLine;
import static org.junit.jupiter.api.Assertions.*;

class CartProjectionTest {

    private final CartProjection projection = new CartProjection();
    private final Product product = new Product("Búa", Money.of(50000, "VND"));

    @Test
    void usesNativeCartToAddNewProduct() {
        assertEquals(3, projection.targetQuantity(null, product, 3));
    }

    @Test
    void addsTheDeltaOnlyOnceForExistingLine() {
        var old = new CartLine(product.getId(), "SKU-01", 2, 60000);
        assertEquals(5, projection.targetQuantity(old, product, Math.addExact(old.getQuantity(), 3)));
        assertEquals(2, old.getQuantity());
    }

    @Test
    void usesNegativeDeltaWhenReducingQuantity() {
        var old = new CartLine(product.getId(), "SKU-01", 5, 60000);
        assertEquals(2, projection.targetQuantity(old, product, 2));
    }

    @Test
    void sameTargetDoesNotDoubleQuantity() {
        var old = new CartLine(product.getId(), "SKU-01", 4, 60000);
        assertEquals(4, projection.targetQuantity(old, product, 4));
    }

    @Test
    void supportsMaximumIntegerQuantityExactly() {
        assertEquals(Integer.MAX_VALUE, projection.targetQuantity(null, product, Integer.MAX_VALUE));
    }

    @Test
    void rejectsZeroNegativeAndMismatchingProduct() {
        assertThrows(IllegalArgumentException.class, () -> projection.targetQuantity(null, product, 0));
        assertThrows(IllegalArgumentException.class, () -> projection.targetQuantity(null, product, -1));
        var another = new Product("Kìm", Money.of(30000, "VND"));
        var line = new CartLine(another.getId(), "SKU-02", 1, 30000);
        assertThrows(IllegalArgumentException.class, () -> projection.targetQuantity(line, product, 2));
    }

    @Test
    void usesExplicitCurrentVndPriceNotNativeProductPrice() {
        assertEquals(210000L, projection.lineTotalVnd(70000L, 3));
        assertEquals(Money.of(50000, "VND"), product.getPrice());
    }

    @Test
    void rejectsOverflowAndInvalidMoney() {
        assertThrows(ArithmeticException.class, () -> projection.lineTotalVnd(Long.MAX_VALUE, 2));
        assertThrows(IllegalArgumentException.class, () -> projection.lineTotalVnd(0, 2));
        assertThrows(IllegalArgumentException.class, () -> projection.lineTotalVnd(1000, 0));
        assertEquals(Long.MAX_VALUE, projection.lineTotalVnd(Long.MAX_VALUE, 1));
    }
}
