package vn.edu.qnu.toolstore.sale.domain;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.salespointframework.order.Order.OrderIdentifier;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;
import static org.junit.jupiter.api.Assertions.*;

class CheckoutAttemptTest {
    private static final Instant CONFIRMED = Instant.parse("2026-12-31T16:59:59Z");
    private static final UserAccountIdentifier OWNER = UserAccountIdentifier.of("staff-test");
    private static final ProductIdentifier PRODUCT = ProductIdentifier.of("product-test");
    private static final CheckoutLine LINE = new CheckoutLine(PRODUCT, "SKU-01", 2, 125_000);

    private CheckoutAttempt open(List<CheckoutLine> lines) {
        return new CheckoutAttempt(UUID.randomUUID(), OWNER, "session-test", UUID.randomUUID(),
                CONFIRMED, 3, lines);
    }

    private CheckoutAttempt open() {
        return open(List.of(LINE));
    }

    private void payCash(CheckoutAttempt attempt) {
        attempt.selectMethod(PaymentKind.CASH);
        attempt.apply(PaymentDecision.accepted(PaymentInfo.cash(300_000, 50_000)));
    }

    private CheckoutAttempt processing() {
        var attempt = open();
        payCash(attempt);
        attempt.accept(7);
        return attempt;
    }

    @Test
    void startsOpenWithImmutableSnapshotAndNoPaymentResultOrSecurityVersion() {
        var source = new ArrayList<>(List.of(LINE));
        var attempt = open(source);
        source.clear();
        assertEquals(CheckoutState.OPEN, attempt.getState());
        assertEquals(OWNER, attempt.getOwnerId());
        assertEquals(CONFIRMED, attempt.getConfirmedAt());
        assertEquals(3, attempt.getConfirmedCartVersion());
        assertEquals(250_000, attempt.getTotalVnd());
        assertEquals(List.of(LINE), attempt.lines());
        assertThrows(UnsupportedOperationException.class, () -> attempt.lines().clear());
        assertNull(attempt.getSelectedMethod());
        assertNull(attempt.getPayment());
        assertNull(attempt.getResult());
        assertNull(attempt.getAcceptedSecurityVersion());
    }

    @Test
    void rejectsEmptySnapshotAndDuplicateProductEvenWhenSkuDiffers() {
        assertThrows(IllegalArgumentException.class, () -> open(List.of()));
        assertThrows(IllegalArgumentException.class, () -> open(List.of(LINE,
                new CheckoutLine(PRODUCT, "SKU-OTHER", 1, 10))));
    }

    @Test
    void rejectsInvalidLineAndExactArithmeticOverflow() {
        assertThrows(IllegalArgumentException.class, () -> new CheckoutLine(PRODUCT, "", 1, 1));
        assertThrows(IllegalArgumentException.class, () -> new CheckoutLine(PRODUCT, "SKU", 0, 1));
        assertThrows(IllegalArgumentException.class, () -> new CheckoutLine(PRODUCT, "SKU", -1, 1));
        assertThrows(IllegalArgumentException.class, () -> new CheckoutLine(PRODUCT, "SKU", 1, 0));
        assertThrows(ArithmeticException.class, () -> new CheckoutLine(PRODUCT, "SKU", 2, Long.MAX_VALUE));
        var large = new CheckoutLine(PRODUCT, "SKU", 1, Long.MAX_VALUE);
        assertThrows(ArithmeticException.class, () -> open(List.of(large,
                new CheckoutLine(ProductIdentifier.of("second"), "SKU2", 1, 1))));
    }

    @Test
    void acceptsExactMaximumWithoutRounding() {
        var attempt = open(List.of(new CheckoutLine(PRODUCT, "SKU", 1, Long.MAX_VALUE)));
        attempt.selectMethod(PaymentKind.CASH);
        attempt.apply(PaymentDecision.accepted(PaymentInfo.cash(Long.MAX_VALUE, 0)));
        attempt.accept(0);
        assertEquals(Long.MAX_VALUE, attempt.getTotalVnd());
        assertEquals(CheckoutState.PROCESSING, attempt.getState());
    }

    @Test
    void selectingAnotherMethodClearsPaymentButPreservesHeldPrice() {
        var attempt = open();
        payCash(attempt);
        attempt.selectMethod(PaymentKind.CASH);
        assertNotNull(attempt.getPayment());
        attempt.selectMethod(PaymentKind.BANK_TRANSFER);
        assertNull(attempt.getPayment());
        assertEquals(CONFIRMED, attempt.getConfirmedAt());
        assertEquals(250_000, attempt.getTotalVnd());
        attempt.apply(PaymentDecision.accepted(PaymentInfo.transfer("SIM-01")));
        attempt.selectMethod(PaymentKind.CASH);
        assertNull(attempt.getPayment());
        assertEquals(CheckoutState.OPEN, attempt.getState());
    }

    @Test
    void invalidOrInsufficientCashClearsOldPaymentAndKeepsSameOpenAttempt() {
        var attempt = open();
        UUID id = attempt.getAttemptId();
        payCash(attempt);
        attempt.apply(PaymentDecision.retry("Thiếu tiền", 20_000L));
        assertNull(attempt.getPayment());
        assertEquals(CheckoutState.OPEN, attempt.getState());
        assertEquals(id, attempt.getAttemptId());
        assertEquals(250_000, attempt.getTotalVnd());
        assertThrows(IllegalStateException.class, () -> attempt.accept(7));
        attempt.apply(PaymentDecision.retry("Sai định dạng", null));
        attempt.apply(PaymentDecision.accepted(PaymentInfo.cash(250_000, 0)));
        attempt.accept(7);
        assertEquals(CheckoutState.PROCESSING, attempt.getState());
    }

    @Test
    void rejectsCashChangeThatDoesNotEqualConfirmedTotalWithoutChangingExistingPayment() {
        var attempt = open();
        payCash(attempt);
        var prior = attempt.getPayment();
        assertThrows(IllegalArgumentException.class, () -> attempt.apply(
                PaymentDecision.accepted(PaymentInfo.cash(300_000, 30_000))));
        assertSame(prior, attempt.getPayment());
        assertThrows(IllegalArgumentException.class, () -> attempt.apply(
                PaymentDecision.accepted(PaymentInfo.cash(100_000, 0))));
        assertSame(prior, attempt.getPayment());
    }

    @Test
    void rejectsCrossMethodDecisionAndRetryWithoutSelectedMethod() {
        var attempt = open();
        assertThrows(IllegalStateException.class, () -> attempt.apply(
                PaymentDecision.retry("Lỗi", null)));
        attempt.selectMethod(PaymentKind.BANK_TRANSFER);
        assertThrows(IllegalArgumentException.class, () -> attempt.apply(
                PaymentDecision.retry("Thiếu tiền", 1L)));
        assertThrows(IllegalArgumentException.class, () -> attempt.apply(
                PaymentDecision.accepted(PaymentInfo.cash(250_000, 0))));
        assertEquals(CheckoutState.OPEN, attempt.getState());
        assertNull(attempt.getPayment());
    }

    @Test
    void failedTransferEndsAttemptAndCannotBeResumed() {
        var attempt = open();
        attempt.selectMethod(PaymentKind.BANK_TRANSFER);
        attempt.apply(PaymentDecision.accepted(PaymentInfo.transfer("SIM-01")));
        attempt.apply(PaymentDecision.end("Mô phỏng thất bại"));
        assertEquals(CheckoutState.ENDED, attempt.getState());
        assertNull(attempt.getSelectedMethod());
        assertNull(attempt.getPayment());
        assertNull(attempt.getResult());
        assertThrows(IllegalStateException.class, () -> attempt.selectMethod(PaymentKind.CASH));
        assertThrows(IllegalStateException.class, () -> attempt.accept(7));
    }

    @Test
    void endsOpenAndDiscardsPaymentWithoutMutatingSnapshot() {
        var attempt = open();
        payCash(attempt);
        attempt.end();
        assertEquals(CheckoutState.ENDED, attempt.getState());
        assertEquals(250_000, attempt.getTotalVnd());
        assertNull(attempt.getPayment());
        assertNull(attempt.getSelectedMethod());
        assertThrows(IllegalStateException.class, attempt::end);
        assertThrows(IllegalStateException.class, () -> attempt.fail("Không được"));
    }

    @Test
    void t1AcceptsOnlyOnceAndRecordsSecurityVersion() {
        var attempt = open();
        assertThrows(IllegalStateException.class, () -> attempt.accept(7));
        payCash(attempt);
        assertThrows(IllegalStateException.class, () -> attempt.accept(-1));
        attempt.accept(7);
        assertEquals(CheckoutState.PROCESSING, attempt.getState());
        assertEquals(7L, attempt.getAcceptedSecurityVersion());
        assertThrows(IllegalStateException.class, () -> attempt.accept(8));
        assertEquals(7L, attempt.getAcceptedSecurityVersion());
    }

    @Test
    void processingCannotEndChangeMethodOrApplyPayment() {
        var attempt = processing();
        assertThrows(IllegalStateException.class, attempt::end);
        assertThrows(IllegalStateException.class, () -> attempt.selectMethod(PaymentKind.BANK_TRANSFER));
        assertThrows(IllegalStateException.class, () -> attempt.apply(PaymentDecision.retry("Lỗi", null)));
        assertEquals(CheckoutState.PROCESSING, attempt.getState());
        assertNotNull(attempt.getPayment());
    }

    @Test
    void t2GuardRequiresProcessingAndExactAcceptedVersions() {
        var attempt = processing();
        var payment = attempt.getPayment();
        assertDoesNotThrow(() -> attempt.verifyAcceptedForFinalization(3, 7));
        assertThrows(IllegalStateException.class, () -> attempt.verifyAcceptedForFinalization(4, 7));
        assertThrows(IllegalStateException.class, () -> attempt.verifyAcceptedForFinalization(3, 8));
        assertThrows(IllegalStateException.class, () -> open().verifyAcceptedForFinalization(3, 7));
        assertEquals(CheckoutState.PROCESSING, attempt.getState());
        assertSame(payment, attempt.getPayment());
        assertNull(attempt.getResult());
        attempt.complete(SaleResult.completed(attempt.getAttemptId(), OrderIdentifier.of("order-1"), "DH-ABCD1234"));
        assertThrows(IllegalStateException.class, () -> attempt.verifyAcceptedForFinalization(3, 7));
    }

    @Test
    void completionRequiresProcessingAndMatchingAttempt() {
        var attempt = open();
        var order = OrderIdentifier.of("order-1");
        var result = SaleResult.completed(attempt.getAttemptId(), order, "DH-ABCD1234");
        assertThrows(IllegalStateException.class, () -> attempt.complete(result));
        payCash(attempt);
        attempt.accept(7);
        var foreign = SaleResult.completed(UUID.randomUUID(), order, "DH-ABCD1234");
        assertThrows(IllegalArgumentException.class, () -> attempt.complete(foreign));
        assertThrows(IllegalArgumentException.class, () -> attempt.complete(
                SaleResult.failed(attempt.getAttemptId(), "Lỗi")));
        assertEquals(CheckoutState.PROCESSING, attempt.getState());
        assertNull(attempt.getResult());
        attempt.complete(result);
        assertEquals(CheckoutState.COMPLETED, attempt.getState());
        assertSame(result, attempt.getResult());
        assertEquals(order, result.getOrderId());
        assertEquals("DH-ABCD1234", result.getOrderCode());
    }

    @Test
    void completedResultCannotBeOverwrittenByRepeatedOrFailedTransition() {
        var attempt = processing();
        var result = SaleResult.completed(attempt.getAttemptId(), OrderIdentifier.of("order-1"), "DH-ABCD1234");
        attempt.complete(result);
        assertThrows(IllegalStateException.class, () -> attempt.complete(
                SaleResult.completed(attempt.getAttemptId(), OrderIdentifier.of("order-2"), "DH-DCBA4321")));
        assertThrows(IllegalStateException.class, () -> attempt.fail("Lỗi sau commit"));
        assertThrows(IllegalStateException.class, attempt::end);
        assertSame(result, attempt.getResult());
    }

    @Test
    void failedOnlyFromProcessingAndKeepsOriginalResult() {
        var attempt = open();
        assertThrows(IllegalStateException.class, () -> attempt.fail("Chưa tiếp nhận"));
        payCash(attempt);
        attempt.accept(7);
        assertThrows(IllegalArgumentException.class, () -> attempt.fail(" "));
        assertEquals(CheckoutState.PROCESSING, attempt.getState());
        attempt.fail("T2 đã rollback");
        var result = attempt.getResult();
        assertEquals(CheckoutState.FAILED, result.getState());
        assertNull(result.getOrderId());
        assertNull(result.getOrderCode());
        assertEquals("T2 đã rollback", result.getMessage());
        assertThrows(IllegalStateException.class, () -> attempt.fail("Khác"));
        assertSame(result, attempt.getResult());
    }
}
