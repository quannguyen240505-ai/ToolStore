package vn.edu.qnu.toolstore.sale.domain;

import static org.junit.jupiter.api.Assertions.*;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.javamoney.moneta.Money;
import org.salespointframework.catalog.Product;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;

class ToolStoreOrderTest {
    @Test void usesHeldVndAndNativeProductIdentityWithoutMutatingCatalog() {
        var product = new Product("Tên hiện hành", Money.of(130_000, "VND"));
        var snapshot = new CheckoutLine(product.getId(), "SP-01", 2, 100_000);
        var order = new ToolStoreOrder(UUID.randomUUID(), "DH-ABC12345",
                UserAccountIdentifier.of("fixture"), "Người bán", Instant.EPOCH,
                PaymentInfo.cash(250_000, 50_000));
        assertEquals(Money.of(0, "VND"), order.getTotal());
        var line = order.addLockedLine(snapshot, product.getName());
        order.verifyReady(200_000);
        assertEquals(product.getId(), line.getProductIdentifier());
        assertEquals(200_000, line.getPrice().getNumber().longValueExact());
        assertEquals("SP-01", order.getLineDetails().getFirst().getSku());
        assertEquals(100_000, order.getLineDetails().getFirst().getUnitPriceVnd());
        product.setName("Tên đã đổi");
        product.setPrice(Money.of(140_000, "VND"));
        assertEquals("Tên hiện hành", line.getProductName());
        assertEquals(Money.of(200_000, "VND"), order.getTotal());
        assertThrows(IllegalStateException.class, () -> order.addLockedLine(snapshot, product.getName()));
    }

    @Test void rejectsPaymentAndTotalMismatch() {
        var product = new Product("Kìm", Money.of(50_000, "VND"));
        var order = new ToolStoreOrder(UUID.randomUUID(), "DH-ABC12346",
                UserAccountIdentifier.of("fixture"), "Người bán", Instant.EPOCH,
                PaymentInfo.cash(100_000, 20_000));
        order.addLockedLine(new CheckoutLine(product.getId(), "SP-01", 1, 50_000), "Kìm");
        assertThrows(IllegalStateException.class, () -> order.verifyReady(50_000));
    }
}
