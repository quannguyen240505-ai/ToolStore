package vn.edu.qnu.toolstore.sale.service.payment;

import java.util.Arrays;
import org.junit.jupiter.api.Test;
import vn.edu.qnu.toolstore.sale.domain.PaymentDecisionKind;
import vn.edu.qnu.toolstore.sale.domain.PaymentInput;
import vn.edu.qnu.toolstore.sale.domain.PaymentKind;
import static org.junit.jupiter.api.Assertions.*;

class TransferStrategyTest {

    private static class FixtureSimulator extends TransferSimulator {
        private final SimulationResult outcome;
        private long receivedTotal;
        private int invocations;

        FixtureSimulator(SimulationResult outcome) {
            this.outcome = outcome;
        }

        @Override
        public SimulationResult simulate(long totalVnd) {
            receivedTotal = totalVnd;
            invocations++;
            return outcome;
        }
    }

    @Test
    void acceptsOnlyServerGeneratedResultForConfirmedTotal() {
        var sim = new FixtureSimulator(new SimulationResult(true, 250_000, "SIM-001"));
        var strategy = new TransferStrategy(sim);
        assertEquals(PaymentKind.BANK_TRANSFER, strategy.supports());
        var result = strategy.evaluate(250_000, PaymentInput.transfer());
        assertEquals(1, sim.invocations);
        assertEquals(250_000L, sim.receivedTotal);
        assertEquals(PaymentDecisionKind.ACCEPTED, result.kind());
        assertEquals("SIM-001", result.info().getTransferCode());
        assertNull(result.info().getCashGivenVnd());
        assertNull(result.info().getChangeVnd());
    }

    @Test
    void unsuccessfulResultsEndWithoutPaymentRegardlessOfAmountAndCode() {
        for (var outcome : Arrays.asList(null, new SimulationResult(false, 250_000, "SIM-001"),
                new SimulationResult(false, 100_000, null))) {
            var sim = new FixtureSimulator(outcome);
            var result = new TransferStrategy(sim).evaluate(250_000, PaymentInput.transfer());
            assertEquals(PaymentDecisionKind.END, result.kind());
            assertNull(result.info());
            assertNull(result.shortfallVnd());
            assertEquals(1, sim.invocations);
        }
    }

    @Test
    void successfulFlagCannotOverrideWrongAmount() {
        for (long wrong : new long[] {0, -1, 249_999, 250_001, Long.MAX_VALUE}) {
            var sim = new FixtureSimulator(new SimulationResult(true, wrong, "SIM-001"));
            var result = new TransferStrategy(sim).evaluate(250_000, PaymentInput.transfer());
            assertEquals(PaymentDecisionKind.END, result.kind());
            assertNull(result.info());
        }
    }

    @Test
    void missingOrUnstorableTransferCodeEndsAttempt() {
        for (String invalid : Arrays.asList(null, "", " ", "A".repeat(256))) {
            var sim = new FixtureSimulator(new SimulationResult(true, 250_000, invalid));
            var result = new TransferStrategy(sim).evaluate(250_000, PaymentInput.transfer());
            assertEquals(PaymentDecisionKind.END, result.kind());
            assertNull(result.info());
        }
    }

    @Test
    void noSimulationForInvalidTotalOrWrongRequest() {
        var sim = new FixtureSimulator(new SimulationResult(true, 1, "SIM-001"));
        var strategy = new TransferStrategy(sim);
        assertThrows(IllegalArgumentException.class, () -> strategy.evaluate(0, PaymentInput.transfer()));
        assertThrows(IllegalArgumentException.class, () -> strategy.evaluate(-1, PaymentInput.transfer()));
        assertThrows(IllegalArgumentException.class, () -> strategy.evaluate(1, PaymentInput.cash("1")));
        assertThrows(IllegalArgumentException.class, () -> strategy.evaluate(1, null));
        assertEquals(0, sim.invocations);
    }

    @Test
    void technicalFailurePropagatesInsteadOfFakingBusinessResult() {
        var exception = new IllegalStateException("Lỗi kỹ thuật");
        var strategy = new TransferStrategy(new TransferSimulator() {
            @Override
            public SimulationResult simulate(long total) {
                throw exception;
            }
        });
        assertSame(exception, assertThrows(IllegalStateException.class,
                () -> strategy.evaluate(250_000, PaymentInput.transfer())));
    }

    @Test
    void maximumLongAmountIsComparedExactly() {
        var sim = new FixtureSimulator(new SimulationResult(true, Long.MAX_VALUE, "SIM-MAX"));
        var result = new TransferStrategy(sim).evaluate(Long.MAX_VALUE, PaymentInput.transfer());
        assertEquals(PaymentDecisionKind.ACCEPTED, result.kind());
        assertEquals(Long.MAX_VALUE, sim.receivedTotal);
    }
}
