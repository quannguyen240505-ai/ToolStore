package vn.edu.qnu.toolstore.cart.service;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.salespointframework.catalog.Product.ProductIdentifier;
import vn.edu.qnu.toolstore.cart.domain.CartLine;
import static org.junit.jupiter.api.Assertions.*;

class CartInspectionTest {

    private final CartProjection projection = new CartProjection();

    @Test
    void priceChangeAndAllStockStatusProblemsAreReportedTogether() {
        var old = line("P1", 3, 10000);
        var view = projection.inspectLine(old, "SKU-P1", "Búa", 12000, false, 0);
        assertTrue(view.priceChanged());
        assertEquals(List.of(CartLineView.Issue.NOT_FOR_SALE, CartLineView.Issue.OUT_OF_STOCK), view.issues());
        assertEquals(36000, view.lineTotalVnd());
        assertEquals(10000, old.getLastSeenUnitPriceVnd());
    }

    @Test
    void insufficientStockIsDifferentFromOutOfStock() {
        var view = projection.inspectLine(line("P1", 5, 10000), "SKU", "Búa", 10000, true, 4);
        assertEquals(List.of(CartLineView.Issue.INSUFFICIENT_STOCK), view.issues());
        assertFalse(view.priceChanged());
    }

    @Test
    void priceChangeAloneDoesNotMakeValidCartIneligible() {
        var view = projection.inspectLine(line("P1", 2, 10000), "SKU", "Búa", 12000, true, 2);
        assertTrue(view.priceChanged());
        assertTrue(projection.eligible(List.of(view)));
    }

    @Test
    void totalsIncludeAllLinesAndStayProvisionalWhenAnyHasIssues() {
        var valid = projection.inspectLine(line("P1", 2, 10000), "SKU1", "Búa", 12000, true, 4);
        var invalid = projection.inspectLine(line("P2", 3, 5000), "SKU2", "Kìm", 6000, false, 1);
        assertEquals(42000, projection.totalVnd(List.of(valid, invalid)));
        assertFalse(projection.eligible(List.of(valid, invalid)));
        assertEquals(2, invalid.issues().size());
        assertTrue(invalid.priceChanged());
        assertEquals(0, projection.totalVnd(List.of()));
        assertFalse(projection.eligible(List.of()));
    }

    @Test
    void overflowAtSumAndLineBoundaryIsRejected() {
        var first = projection.inspectLine(line("P1", 1, 1), "SKU", "Búa", Long.MAX_VALUE, true, 5);
        var second = projection.inspectLine(line("P2", 1, 1), "SKU2", "Kìm", 1, true, 5);
        assertThrows(ArithmeticException.class, () -> projection.totalVnd(List.of(first, second)));
        assertThrows(ArithmeticException.class, () ->
                projection.inspectLine(line("P3", 2, 1), "SKU3", "Cưa", Long.MAX_VALUE, true, 2));
    }

    @Test
    void invalidResolvedDataIsNotSilentlyReplacedWithZero() {
        var old = line("P1", 1, 1);
        assertThrows(IllegalArgumentException.class, () -> projection.inspectLine(old, "SKU", "Búa", 1, true, -1));
        assertThrows(IllegalArgumentException.class, () -> projection.inspectLine(old, "SKU", "Búa", 0, true, 1));
    }

    private CartLine line(String id, int qty, long oldPrice) {
        return new CartLine(ProductIdentifier.of(id), "SKU-" + id, qty, oldPrice);
    }
}
