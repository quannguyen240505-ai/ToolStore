package vn.edu.qnu.toolstore.sale.service.payment;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;
import vn.edu.qnu.toolstore.sale.domain.CheckoutAttempt;
import vn.edu.qnu.toolstore.sale.domain.CheckoutLine;
import vn.edu.qnu.toolstore.sale.domain.CheckoutState;
import vn.edu.qnu.toolstore.sale.domain.PaymentInput;
import vn.edu.qnu.toolstore.sale.domain.PaymentKind;
import static org.junit.jupiter.api.Assertions.*;

class PaymentStrategyFlowTest {

    private static CheckoutAttempt open() {
        return new CheckoutAttempt(UUID.randomUUID(), UserAccountIdentifier.of("staff-fixture"),
                "session-fixture", UUID.randomUUID(), Instant.parse("2026-12-31T16:59:59Z"),
                7, List.of(new CheckoutLine(ProductIdentifier.of("fixture-product"), "SKU-1", 2, 125_000)));
    }

    @Test
    void cashRetryKeepsSnapshotAndThenCanAcceptOriginalConfirmedPrice() {
        var attempt = open();
        var cash = new CashStrategy();
        attempt.selectMethod(cash.supports());
        attempt.apply(cash.evaluate(attempt.getTotalVnd(), PaymentInput.cash("100000")));
        assertEquals(CheckoutState.OPEN, attempt.getState());
        assertNull(attempt.getPayment());
        attempt.apply(cash.evaluate(attempt.getTotalVnd(), PaymentInput.cash("250000")));
        assertEquals(250_000, attempt.getTotalVnd());
        attempt.accept(8);
        assertEquals(CheckoutState.PROCESSING, attempt.getState());
    }

    @Test
    void switchesMethodAndWrongTransferEndsWithoutRetainingCash() {
        var attempt = open();
        var cash = new CashStrategy();
        var transfer = new TransferStrategy(new TransferSimulator() {
            @Override
            public SimulationResult simulate(long totalVnd) {
                return new SimulationResult(true, totalVnd - 1, "SIM-WRONG");
            }
        });
        attempt.selectMethod(cash.supports());
        attempt.apply(cash.evaluate(attempt.getTotalVnd(), PaymentInput.cash("300000")));
        assertNotNull(attempt.getPayment());
        attempt.selectMethod(transfer.supports());
        assertNull(attempt.getPayment());
        attempt.apply(transfer.evaluate(attempt.getTotalVnd(), PaymentInput.transfer()));
        assertEquals(CheckoutState.ENDED, attempt.getState());
        assertNull(attempt.getPayment());
        assertNull(attempt.getSelectedMethod());
        assertEquals(250_000, attempt.getTotalVnd());
        assertThrows(IllegalStateException.class, () -> attempt.accept(8));
    }

    @Test
    void successfulTransferCanAcceptButNotFabricateOrderResult() {
        var attempt = open();
        var transfer = new TransferStrategy(new TransferSimulator() {
            @Override
            public SimulationResult simulate(long totalVnd) {
                return new SimulationResult(true, totalVnd, "SIM-OK");
            }
        });
        attempt.selectMethod(transfer.supports());
        attempt.apply(transfer.evaluate(attempt.getTotalVnd(), PaymentInput.transfer()));
        attempt.accept(8);
        assertEquals(CheckoutState.PROCESSING, attempt.getState());
        assertEquals(PaymentKind.BANK_TRANSFER, attempt.getPayment().getMethod());
        assertNull(attempt.getResult());
    }
}
