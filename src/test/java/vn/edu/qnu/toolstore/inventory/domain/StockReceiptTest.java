package vn.edu.qnu.toolstore.inventory.domain;

import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;
import static org.junit.jupiter.api.Assertions.*;

class StockReceiptTest {

    private static final ProductIdentifier PRODUCT = ProductIdentifier.of("fixture-product");
    private static final LocalDateTime TIME = LocalDateTime.of(2026, 12, 29, 9, 0);
    private final StockReceipt receipt = new StockReceipt(UserAccountIdentifier.of("fixture-user"));

    @Test
    void draftMergesSameProductAndSupportsUpdatingAndRemoving() {
        assertEquals(ReceiptState.DRAFT, receipt.getState());
        assertNull(receipt.getReceiptCode());
        assertNull(receipt.getReceivedAt());
        receipt.addLine(PRODUCT, 2);
        receipt.addLine(PRODUCT, 3);
        assertEquals(1, receipt.getLines().size());
        assertEquals(5, receipt.getLines().getFirst().getQuantity());
        receipt.updateLine(PRODUCT, 1);
        assertEquals(1, receipt.getLines().getFirst().getQuantity());
        receipt.removeLine(PRODUCT);
        assertTrue(receipt.getLines().isEmpty());
    }

    @Test
    void invalidOrOverflowingQuantityDoesNotChangeDraft() {
        assertThrows(IllegalArgumentException.class, () -> receipt.addLine(PRODUCT, 0));
        receipt.addLine(PRODUCT, Integer.MAX_VALUE);
        assertThrows(ArithmeticException.class, () -> receipt.addLine(PRODUCT, 1));
        assertThrows(IllegalArgumentException.class, () -> receipt.updateLine(PRODUCT, -1));
        assertEquals(Integer.MAX_VALUE, receipt.getLines().getFirst().getQuantity());
    }

    @Test
    void completionRequiresRecordedSnapshotsAndNonEmptyLines() {
        assertThrows(IllegalStateException.class, () -> receipt.complete("PN-fixture", TIME));
        receipt.addLine(PRODUCT, 3);
        assertThrows(IllegalStateException.class, () -> receipt.complete("PN-fixture", TIME));
        assertThrows(IllegalArgumentException.class, () -> receipt.recordStock(PRODUCT, new StockChange(4, 6)));
        receipt.recordStock(PRODUCT, new StockChange(4, 7));
        receipt.updateLine(PRODUCT, 5);
        assertThrows(IllegalStateException.class, () -> receipt.complete("PN-fixture", TIME));
        assertEquals(ReceiptState.DRAFT, receipt.getState());
    }

    @Test
    void completedReceiptRejectsEveryMutationAndPreservesHistory() {
        receipt.addLine(PRODUCT, 3);
        receipt.changeNote("Fixture");
        receipt.recordStock(PRODUCT, new StockChange(4, 7));
        receipt.complete("PN-fixture", TIME);
        assertEquals(ReceiptState.COMPLETED, receipt.getState());
        assertEquals(4, receipt.getLines().getFirst().getQuantityBefore());
        assertEquals(7, receipt.getLines().getFirst().getQuantityAfter());
        assertThrows(IllegalStateException.class, () -> receipt.addLine(PRODUCT, 1));
        assertThrows(IllegalStateException.class, () -> receipt.updateLine(PRODUCT, 1));
        assertThrows(IllegalStateException.class, () -> receipt.removeLine(PRODUCT));
        assertThrows(IllegalStateException.class, () -> receipt.changeNote("Changed"));
        assertThrows(IllegalStateException.class, () -> receipt.recordStock(PRODUCT, new StockChange(7, 10)));
        assertThrows(IllegalStateException.class, () -> receipt.complete("PN-other", TIME.plusMinutes(1)));
        assertThrows(UnsupportedOperationException.class, () -> receipt.getLines().clear());
        assertEquals("PN-fixture", receipt.getReceiptCode());
        assertEquals(TIME, receipt.getReceivedAt());
    }
}
