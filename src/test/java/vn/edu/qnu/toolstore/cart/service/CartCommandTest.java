package vn.edu.qnu.toolstore.cart.service;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.salespointframework.catalog.Product.ProductIdentifier;
import vn.edu.qnu.toolstore.cart.domain.CartMutationReceipt;
import static org.junit.jupiter.api.Assertions.*;
import static vn.edu.qnu.toolstore.cart.service.CartCommand.Action.*;

class CartCommandTest {

    private final UUID request = UUID.randomUUID();
    private final ProductIdentifier product = ProductIdentifier.of("product-1");

    @Test
    void identicalRetryHasSameFingerprint() {
        var first = new CartCommand(request, 3, ADD, product, 2);
        var retry = new CartCommand(request, 3, ADD, ProductIdentifier.of("product-1"), 2);
        assertEquals(first.commandHash(), retry.commandHash());
        assertTrue(first.commandHash().matches("[0-9a-f]{64}"));
    }

    @Test
    void differentPayloadChangesFingerprint() {
        var original = new CartCommand(request, 3, ADD, product, 2).commandHash();
        assertNotEquals(original, new CartCommand(request, 3, ADD, product, 3).commandHash());
        assertNotEquals(original, new CartCommand(request, 4, ADD, product, 2).commandHash());
        assertNotEquals(original, new CartCommand(request, 3, SET, product, 2).commandHash());
        assertNotEquals(original, new CartCommand(request, 3, ADD,
                ProductIdentifier.of("product-2"), 2).commandHash());
    }

    @Test
    void allFourMutationShapesAreValidated() {
        assertDoesNotThrow(() -> new CartCommand(request, 0, ADD, product, 1));
        assertDoesNotThrow(() -> new CartCommand(request, 0, SET, product, 1));
        assertDoesNotThrow(() -> new CartCommand(request, 0, REMOVE, product, null));
        assertDoesNotThrow(() -> new CartCommand(request, 0, CLEAR, null, null));
        assertThrows(IllegalArgumentException.class, () -> new CartCommand(request, 0, ADD, product, 0));
        assertThrows(IllegalArgumentException.class, () -> new CartCommand(request, 0, SET, product, null));
        assertThrows(IllegalArgumentException.class, () -> new CartCommand(request, 0, REMOVE, product, 1));
        assertThrows(IllegalArgumentException.class, () -> new CartCommand(request, 0, CLEAR, product, null));
        assertThrows(IllegalArgumentException.class, () -> new CartCommand(request, -1, CLEAR, null, null));
    }

    @Test
    void receiptRetainsStableIdentityAndCommittedVersion() {
        var cartId = UUID.randomUUID();
        var hash = new CartCommand(request, 0, ADD, product, 2).commandHash();
        var receipt = new CartMutationReceipt(cartId, request, hash, 1);
        assertEquals(cartId, receipt.getCartId());
        assertEquals(request, receipt.getRequestId());
        assertEquals(hash, receipt.getCommandHash());
        assertEquals(1, receipt.getCommittedVersion());
        assertNotEquals(new CartMutationReceipt.Key(cartId, request),
                new CartMutationReceipt.Key(UUID.randomUUID(), request));
        assertThrows(IllegalArgumentException.class, () -> new CartMutationReceipt(cartId, request, hash, 0));
    }
}
