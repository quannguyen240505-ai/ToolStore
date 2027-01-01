package vn.edu.qnu.toolstore.integration;

import java.time.Instant;
import java.util.UUID;
import org.javamoney.moneta.Money;
import org.junit.jupiter.api.Test;
import org.salespointframework.catalog.Product;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.salespointframework.order.Cart;
import org.salespointframework.order.Order;
import org.salespointframework.quantity.Quantity;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;
import vn.edu.qnu.toolstoremapping.MappingPaymentInfo;
import vn.edu.qnu.toolstoremapping.MappingToolStoreOrder;
import static org.junit.jupiter.api.Assertions.*;

class SalespointVndTest {

    @Test
    void nativeEmptyCartAndOrderDefaultToEuro() {
        assertEquals("EUR", new Cart().getPrice().getCurrency().getCurrencyCode());
        assertEquals("EUR", new Order(UserAccountIdentifier.of("fixture-staff")).getTotal().getCurrency()
                .getCurrencyCode());
    }

    @Test
    void nativeOrderWithVndAndNoChargesHasIncompatibleCurrencies() {
        var nativeOrder = new Order(UserAccountIdentifier.of("fixture-staff"));
        nativeOrder.addOrderLine(new Product("Fixture", Money.of(120_000, "VND")), Quantity.of(2));
        assertThrows(javax.money.MonetaryException.class, nativeOrder::getTotal);
    }

    @Test
    void lockedPriceAdapterUsesOriginalProductIdAndVndWithoutChangingOriginal() {
        var original = new Product("Current name", Money.of(150_000, "VND"));
        var order = new MappingToolStoreOrder(UserAccountIdentifier.of("fixture-staff"),
                "DH-TEST0001", UUID.randomUUID(), "Fixture", Instant.EPOCH,
                MappingPaymentInfo.cash(250_000, 10_000));
        assertEquals(Money.of(0, "VND"), order.getTotal());
        var line = order.addLockedLine(original.getId(), "SP-FIXTURE", "Historical name", 2, 120_000);
        assertEquals(original.getId(), line.getProductIdentifier());
        assertEquals("Historical name", line.getProductName());
        assertEquals(Money.of(240_000, "VND"), line.getPrice());
        assertEquals(Money.of(240_000, "VND"), order.getTotal());
        assertEquals(Money.of(150_000, "VND"), original.getPrice());
        assertEquals("Current name", original.getName());
        assertEquals(ProductIdentifier.of(original.getId().toString()), order.details().getFirst().getProductId());
    }
}
