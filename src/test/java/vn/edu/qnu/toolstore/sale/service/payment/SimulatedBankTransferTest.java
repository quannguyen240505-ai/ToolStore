package vn.edu.qnu.toolstore.sale.service.payment;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class SimulatedBankTransferTest {

    @Test
    void createsServerGeneratedReferenceForExactTotal() {
        var simulator = new SimulatedBankTransfer();
        var first = simulator.simulate(325_000);
        var next = simulator.simulate(325_000);
        assertTrue(first.success());
        assertEquals(325_000L, first.amountVnd());
        assertTrue(first.code().matches("MP-[0-9a-f-]{36}"));
        assertNotEquals(first.code(), next.code());
        assertEquals(Long.MAX_VALUE, simulator.simulate(Long.MAX_VALUE).amountVnd());
    }

    @Test
    void rejectsInvalidTotal() {
        var simulator = new SimulatedBankTransfer();
        assertThrows(IllegalArgumentException.class, () -> simulator.simulate(0));
        assertThrows(IllegalArgumentException.class, () -> simulator.simulate(-1));
    }
}
