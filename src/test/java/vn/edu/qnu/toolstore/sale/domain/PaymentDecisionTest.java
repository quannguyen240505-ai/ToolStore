package vn.edu.qnu.toolstore.sale.domain;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.salespointframework.order.Order.OrderIdentifier;
import static org.junit.jupiter.api.Assertions.*;

class PaymentDecisionTest {

    @Test
    void cashAndTransferStoreOnlyRelevantFields() {
        var cash = PaymentInfo.cash(300_000, 50_000);
        assertEquals(PaymentKind.CASH, cash.getMethod());
        assertEquals(300_000L, cash.getCashGivenVnd());
        assertEquals(50_000L, cash.getChangeVnd());
        assertNull(cash.getTransferCode());
        var transfer = PaymentInfo.transfer("SIM-01");
        assertEquals(PaymentKind.BANK_TRANSFER, transfer.getMethod());
        assertNull(transfer.getCashGivenVnd());
        assertNull(transfer.getChangeVnd());
        assertEquals("SIM-01", transfer.getTransferCode());
    }

    @Test
    void rejectsImpossiblePaymentFacts() {
        assertThrows(IllegalArgumentException.class, () -> PaymentInfo.cash(0, 0));
        assertThrows(IllegalArgumentException.class, () -> PaymentInfo.cash(-1, 0));
        assertThrows(IllegalArgumentException.class, () -> PaymentInfo.cash(1, -1));
        assertThrows(IllegalArgumentException.class, () -> PaymentInfo.cash(5, 5));
        assertThrows(IllegalArgumentException.class, () -> PaymentInfo.transfer(null));
        assertThrows(IllegalArgumentException.class, () -> PaymentInfo.transfer(" "));
    }

    @Test
    void decisionPayloadMatchesDiscriminator() {
        var payment = PaymentInfo.cash(1, 0);
        assertThrows(IllegalArgumentException.class, () -> PaymentDecision.accepted(null));
        assertThrows(IllegalArgumentException.class, () -> new PaymentDecision(
                PaymentDecisionKind.RETRY, payment, "Lỗi", null));
        assertThrows(IllegalArgumentException.class, () -> PaymentDecision.retry("Thiếu", 0L));
        assertThrows(IllegalArgumentException.class, () -> PaymentDecision.retry("Thiếu", -1L));
        assertThrows(IllegalArgumentException.class, () -> PaymentDecision.end(null));
        assertThrows(IllegalArgumentException.class, () -> new PaymentDecision(
                PaymentDecisionKind.END, null, "Lỗi", 1L));
        assertEquals(1L, PaymentDecision.retry("Thiếu", 1L).shortfallVnd());
        assertEquals(PaymentDecisionKind.ACCEPTED, PaymentDecision.accepted(payment).kind());
        assertEquals(PaymentDecisionKind.END, PaymentDecision.end("Lỗi mô phỏng").kind());
    }

    @Test
    void saleResultNeverFabricatesOrderForUnknownOrFailedState() {
        UUID attemptId = UUID.randomUUID();
        var pending = SaleResult.status(attemptId, CheckoutState.PROCESSING);
        assertNull(pending.getOrderId());
        assertNull(pending.getOrderCode());
        var failed = SaleResult.failed(attemptId, "Rollback đã xác định");
        assertNull(failed.getOrderId());
        assertNull(failed.getOrderCode());
        assertThrows(IllegalArgumentException.class, () -> SaleResult.status(attemptId, CheckoutState.FAILED));
        assertThrows(IllegalArgumentException.class, () -> SaleResult.status(attemptId, CheckoutState.COMPLETED));
        assertThrows(IllegalArgumentException.class, () -> SaleResult.completed(attemptId, null, "DH-ABCD1234"));
        assertThrows(IllegalArgumentException.class, () -> SaleResult.completed(attemptId,
                OrderIdentifier.of("order"), "DH-invalid"));
        assertEquals("DH-ABCD1234", SaleResult.completed(attemptId,
                OrderIdentifier.of("order"), "DH-ABCD1234").getOrderCode());
    }
}
