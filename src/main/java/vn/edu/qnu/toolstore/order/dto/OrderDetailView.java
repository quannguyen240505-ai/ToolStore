package vn.edu.qnu.toolstore.order.dto;

import java.time.Instant;
import java.util.List;
import org.salespointframework.order.OrderStatus;
import vn.edu.qnu.toolstore.sale.domain.PaymentKind;

public final class OrderDetailView extends OrderHistoryItem {
    private final List<OrderLineView> lines;
    private final PaymentKind paymentMethod;
    private final Long cashReceivedVnd;
    private final Long changeVnd;
    private final String simulatedTransactionCode;

    public OrderDetailView(String code, Instant soldAt, OrderStatus status, long totalVnd,
            String sellerName, List<OrderLineView> lines, PaymentKind paymentMethod,
            Long cashReceivedVnd, Long changeVnd, String simulatedTransactionCode) {
        super(code, soldAt, status, totalVnd, sellerName);
        this.lines = List.copyOf(lines);
        this.paymentMethod = paymentMethod;
        this.cashReceivedVnd = cashReceivedVnd;
        this.changeVnd = changeVnd;
        this.simulatedTransactionCode = simulatedTransactionCode;
    }

    public List<OrderLineView> getLines() {
        return lines;
    }

    public PaymentKind getPaymentMethod() {
        return paymentMethod;
    }

    public Long getCashReceivedVnd() {
        return cashReceivedVnd;
    }

    public Long getChangeVnd() {
        return changeVnd;
    }

    public String getSimulatedTransactionCode() {
        return simulatedTransactionCode;
    }
}
