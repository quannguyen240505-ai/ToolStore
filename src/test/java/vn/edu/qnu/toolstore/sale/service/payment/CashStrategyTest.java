package vn.edu.qnu.toolstore.sale.service.payment;

import java.util.Arrays;
import org.junit.jupiter.api.Test;
import vn.edu.qnu.toolstore.sale.domain.PaymentDecisionKind;
import vn.edu.qnu.toolstore.sale.domain.PaymentInput;
import vn.edu.qnu.toolstore.sale.domain.PaymentKind;
import static org.junit.jupiter.api.Assertions.*;

class CashStrategyTest {

    private final CashStrategy strategy = new CashStrategy();

    @Test
    void supportsCashAndReturnsExactChangeForOverpayment() {
        assertEquals(PaymentKind.CASH, strategy.supports());
        var decision = strategy.evaluate(250_000, PaymentInput.cash("300000"));
        assertEquals(PaymentDecisionKind.ACCEPTED, decision.kind());
        assertEquals(300_000L, decision.info().getCashGivenVnd());
        assertEquals(50_000L, decision.info().getChangeVnd());
        assertNull(decision.reason());
        assertNull(decision.shortfallVnd());
    }

    @Test
    void exactPaymentHasZeroChangeAndLeadingZerosDoNotChangeValue() {
        var result = strategy.evaluate(250_000, PaymentInput.cash("000250000"));
        assertEquals(PaymentDecisionKind.ACCEPTED, result.kind());
        assertEquals(250_000L, result.info().getCashGivenVnd());
        assertEquals(0L, result.info().getChangeVnd());
    }

    @Test
    void shortfallIsExactForZeroAndInsufficientCash() {
        for (String actual : Arrays.asList("0", "249999", "100000")) {
            var decision = strategy.evaluate(250_000, PaymentInput.cash(actual));
            assertEquals(PaymentDecisionKind.RETRY, decision.kind());
            assertEquals(250_000L - Long.parseLong(actual), decision.shortfallVnd());
            assertNull(decision.info());
        }
    }

    @Test
    void malformedInputDoesNotCreatePaymentOrFabricateShortfall() {
        for (String invalid : Arrays.asList(null, "", " ", "-1", "+1", "1.5", "1,000",
                " 1000", "1000 ", "1e3", "１２３", "١٢٣", "1000\n", "12a")) {
            var decision = strategy.evaluate(250_000, PaymentInput.cash(invalid));
            assertEquals(PaymentDecisionKind.RETRY, decision.kind(), String.valueOf(invalid));
            assertNull(decision.info(), String.valueOf(invalid));
            assertNull(decision.shortfallVnd(), String.valueOf(invalid));
            assertFalse(decision.reason().isBlank());
        }
    }

    @Test
    void longOverflowAllowsRetryWithoutRounding() {
        for (String invalid : Arrays.asList("9223372036854775808", "9999999999999999999999")) {
            var decision = strategy.evaluate(1, PaymentInput.cash(invalid));
            assertEquals(PaymentDecisionKind.RETRY, decision.kind());
            assertNull(decision.shortfallVnd());
            assertNull(decision.info());
        }
    }

    @Test
    void longBoundaryPreservesExactVnd() {
        var decision = strategy.evaluate(1, PaymentInput.cash(Long.toString(Long.MAX_VALUE)));
        assertEquals(PaymentDecisionKind.ACCEPTED, decision.kind());
        assertEquals(Long.MAX_VALUE - 1, decision.info().getChangeVnd());
        var exact = strategy.evaluate(Long.MAX_VALUE, PaymentInput.cash(Long.toString(Long.MAX_VALUE)));
        assertEquals(0L, exact.info().getChangeVnd());
        assertEquals(Long.MAX_VALUE, strategy.evaluate(Long.MAX_VALUE, PaymentInput.cash("0")).shortfallVnd());
    }

    @Test
    void invalidTotalAndCrossMethodRequestRejectedAsContractViolation() {
        assertThrows(IllegalArgumentException.class, () -> strategy.evaluate(0, PaymentInput.cash("1")));
        assertThrows(IllegalArgumentException.class, () -> strategy.evaluate(-1, PaymentInput.cash("1")));
        assertThrows(IllegalArgumentException.class, () -> strategy.evaluate(1, PaymentInput.transfer()));
        assertThrows(IllegalArgumentException.class, () -> strategy.evaluate(1, null));
    }
}
