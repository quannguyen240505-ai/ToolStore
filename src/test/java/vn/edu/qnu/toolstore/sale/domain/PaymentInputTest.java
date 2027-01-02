package vn.edu.qnu.toolstore.sale.domain;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PaymentInputTest {

    @Test
    void transferRequestCannotCarryCashOrClientSuppliedPaymentFacts() {
        var transfer = PaymentInput.transfer();
        assertTrue(transfer.simulationRequested());
        assertNull(transfer.cashText());
        assertThrows(IllegalArgumentException.class, () -> new PaymentInput("250000", true));
        var cash = PaymentInput.cash("250000");
        assertFalse(cash.simulationRequested());
        assertEquals("250000", cash.cashText());
    }
}
