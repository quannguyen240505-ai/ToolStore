package vn.edu.qnu.toolstore.cart.controller;

import static org.junit.jupiter.api.Assertions.*;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import vn.edu.qnu.toolstore.cart.service.CartCommand;

class CartControllerTest {
    @Test
    void commandCarriesOnlyIdentityQuantityAndExpectedVersion() {
        var id = UUID.randomUUID();
        var command = CartController.command(id.toString(), "12", "ADD", "product-01", "2");
        assertEquals(id, command.requestId());
        assertEquals(12, command.expectedVersion());
        assertEquals(CartCommand.Action.ADD, command.action());
        assertEquals(2, command.quantity());
        assertEquals("product-01", command.productId().toString());
    }

    @Test
    void rejectsInvalidQuantityAndMutationsWithUnexpectedFields() {
        String id = UUID.randomUUID().toString();
        for (String raw : new String[]{"0", "-1", "+2", "1.5", "1e2", "2147483648", ""}) {
            assertThrows(IllegalArgumentException.class,
                    () -> CartController.command(id, "1", "SET", "product-01", raw));
        }
        assertThrows(IllegalArgumentException.class, () -> CartController.command(id, "-1", "CLEAR", null, null));
        assertThrows(IllegalArgumentException.class, () -> CartController.command(id, "1", "CLEAR", "p", null));
        assertThrows(IllegalArgumentException.class, () -> CartController.command(id, "1", "REMOVE", "p", "1"));
        assertThrows(IllegalArgumentException.class, () -> CartController.command("bad", "1", "CLEAR", null, null));
    }

    @Test
    void eachRenderedMutationFormHasItsOwnRequestId() {
        var ids = new CartController.RequestIds();
        assertNotEquals(ids.next(), ids.next());
    }
}
