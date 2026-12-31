package vn.edu.qnu.toolstore.cart.domain;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;
import static org.junit.jupiter.api.Assertions.*;

class StaffCartTest {

    private static final ProductIdentifier HAMMER = ProductIdentifier.of("hammer");
    private static final ProductIdentifier DRILL = ProductIdentifier.of("drill");

    @Test
    void newCartIsEmptyAndOwnedByOneAccount() {
        var owner = owner();
        var cart = new StaffCart(owner);
        assertEquals(owner, cart.getOwnerId());
        assertNotNull(cart.getCartId());
        assertEquals(0, cart.getVersion());
        assertTrue(cart.lines().isEmpty());
    }

    @Test
    void putReplacesTargetQuantityWithoutAddingItTwice() {
        var cart = new StaffCart(owner());
        cart.put(line(HAMMER, 2));
        cart.put(line(HAMMER, 5));
        assertEquals(1, cart.lines().size());
        assertEquals(5, cart.lines().getFirst().getQuantity());
        assertEquals(2, cart.getVersion());
    }

    @Test
    void putPreservesOtherProductAndStoresNewPriceSnapshot() {
        var cart = new StaffCart(owner());
        cart.put(line(HAMMER, 2));
        cart.put(line(DRILL, 1));
        cart.put(new CartLine(HAMMER, "SKU-HAMMER", 2, 95000));
        assertEquals(2, cart.lines().size());
        assertEquals(95000, cart.lines().stream()
                .filter(l -> l.getProductId().equals(HAMMER)).findFirst().orElseThrow().getLastSeenUnitPriceVnd());
        assertEquals(3, cart.getVersion());
    }

    @Test
    void removeOnlySelectedLineWithoutLookingUpProduct() {
        var cart = new StaffCart(owner());
        cart.put(line(HAMMER, 2));
        cart.put(line(DRILL, 1));
        cart.remove(HAMMER);
        assertEquals(DRILL, cart.lines().getFirst().getProductId());
        assertEquals(1, cart.lines().size());
        assertEquals(3, cart.getVersion());
    }

    @Test
    void rejectedRemoveLeavesVersionAndLinesUnchanged() {
        var cart = new StaffCart(owner());
        cart.put(line(HAMMER, 2));
        var before = cart.lines();
        assertThrows(IllegalArgumentException.class, () -> cart.remove(DRILL));
        assertEquals(before, cart.lines());
        assertEquals(1, cart.getVersion());
    }

    @Test
    void clearOnlyAffectsTheTargetCart() {
        var first = new StaffCart(owner());
        var second = new StaffCart(owner());
        first.put(line(HAMMER, 2));
        second.put(line(HAMMER, 7));
        first.clear();
        assertTrue(first.lines().isEmpty());
        assertEquals(2, first.getVersion());
        assertEquals(7, second.lines().getFirst().getQuantity());
        assertEquals(1, second.getVersion());
    }

    @Test
    void acceptedNoOpMutationStillAdvancesRevisionExactlyOnce() {
        var cart = new StaffCart(owner());
        cart.clear();
        assertEquals(1, cart.getVersion());
        var line = line(HAMMER, 2);
        cart.put(line);
        cart.put(line);
        assertEquals(3, cart.getVersion());
    }

    @Test
    void readingDoesNotMutateAndReturnedListCannotBeChanged() {
        var cart = new StaffCart(owner());
        cart.put(line(HAMMER, 2));
        var snapshot = cart.lines();
        assertThrows(UnsupportedOperationException.class, snapshot::clear);
        assertEquals(1, cart.getVersion());
        cart.clear();
        assertEquals(1, snapshot.size());
    }

    @Test
    void invalidLineIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> new CartLine(HAMMER, "SKU", 0, 1000));
        assertThrows(IllegalArgumentException.class, () -> new CartLine(HAMMER, "SKU", -1, 1000));
        assertThrows(IllegalArgumentException.class, () -> new CartLine(HAMMER, "SKU", 1, 0));
        assertThrows(IllegalArgumentException.class, () -> new CartLine(HAMMER, " ", 1, 1000));
        assertThrows(NullPointerException.class, () -> new CartLine(null, "SKU", 1, 1000));
    }

    @Test
    void overflowingSavedLineDoesNotChangeCartOrVersion() {
        var cart = new StaffCart(owner());
        cart.put(line(HAMMER, 2));
        var before = cart.lines();
        assertThrows(ArithmeticException.class, () ->
                cart.put(new CartLine(HAMMER, "SKU", 2, Long.MAX_VALUE)));
        assertEquals(before, cart.lines());
        assertEquals(1, cart.getVersion());
        assertEquals(Long.MAX_VALUE, new CartLine(DRILL, "SKU", 1, Long.MAX_VALUE)
                .getLastSeenUnitPriceVnd());
    }

    private static UserAccountIdentifier owner() {
        return UserAccountIdentifier.of(UUID.randomUUID().toString());
    }

    private static CartLine line(ProductIdentifier id, int amount) {
        return new CartLine(id, "SKU-" + id, amount, 80000);
    }
}
