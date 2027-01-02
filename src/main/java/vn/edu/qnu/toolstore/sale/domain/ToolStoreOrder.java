package vn.edu.qnu.toolstore.sale.domain;

import jakarta.persistence.AttributeOverride;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embedded;
import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import javax.money.MonetaryAmount;
import org.javamoney.moneta.Money;
import org.salespointframework.order.Order;
import org.salespointframework.order.OrderLine;
import org.salespointframework.payment.Cash;
import org.salespointframework.payment.PaymentMethod;
import org.salespointframework.quantity.Quantity;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;

/** Một mô hình đơn duy nhất: tái sử dụng Order/OrderLine của Salespoint và lưu snapshot ToolStore. */
@Entity
// Giữ định danh vật lý đã có của hierarchy Order từ M03; không cần bỏ CHECK hoặc đổi dữ liệu dtype.
@DiscriminatorValue("M03_TOOL_STORE_ORDER")
@org.springframework.modulith.NamedInterface(value = "order-read", propagate = false)
public class ToolStoreOrder extends Order {
    @Column(name = "sale_attempt_id", unique = true, updatable = false)
    private UUID attemptId;
    @Column(name = "sale_order_code", unique = true, updatable = false, length = 11)
    private String orderCode;
    @Column(name = "seller_name_snapshot", updatable = false)
    private String sellerNameSnapshot;
    @Column(name = "sold_at", updatable = false)
    private Instant soldAt;
    @Embedded
    @AttributeOverride(name = "method", column = @Column(name = "sale_payment_kind", updatable = false))
    @AttributeOverride(name = "cashGivenVnd", column = @Column(name = "sale_cash_given_vnd", updatable = false))
    @AttributeOverride(name = "changeVnd", column = @Column(name = "sale_change_vnd", updatable = false))
    @AttributeOverride(name = "transferCode", column = @Column(name = "sale_transfer_code", updatable = false))
    private PaymentInfo paymentInfo;
    @ElementCollection
    @CollectionTable(name = "toolstore_order_line_detail", joinColumns = @JoinColumn(name = "order_id"),
            uniqueConstraints = @UniqueConstraint(columnNames = {"order_id", "product_id"}))
    private List<OrderLineDetail> details = new ArrayList<>();

    protected ToolStoreOrder() { }

    public ToolStoreOrder(UUID attemptId, String orderCode, UserAccountIdentifier seller,
            String sellerNameSnapshot, Instant soldAt, PaymentInfo paymentInfo) {
        super(Objects.requireNonNull(seller), marker(paymentInfo));
        this.attemptId = Objects.requireNonNull(attemptId);
        this.soldAt = Objects.requireNonNull(soldAt);
        if (orderCode == null || !orderCode.matches("DH-[A-Z0-9]{8}")
                || sellerNameSnapshot == null || sellerNameSnapshot.isBlank()) {
            throw new IllegalArgumentException("Thông tin đơn không hợp lệ");
        }
        this.orderCode = orderCode;
        this.sellerNameSnapshot = sellerNameSnapshot;
        this.paymentInfo = paymentInfo.getMethod() == PaymentKind.CASH
                ? PaymentInfo.cash(paymentInfo.getCashGivenVnd(), paymentInfo.getChangeVnd())
                : PaymentInfo.transfer(paymentInfo.getTransferCode());
    }

    private static PaymentMethod marker(PaymentInfo info) {
        return Objects.requireNonNull(info).getMethod() == PaymentKind.CASH ? Cash.CASH : new SimulatedTransferMethod();
    }

    public OrderLine addLockedLine(CheckoutLine line, String productName) {
        Objects.requireNonNull(line);
        if (!isOpen() || details.stream().anyMatch(detail -> detail.getProductId().equals(line.getProductId()))) {
            throw new IllegalStateException("Không thể thêm dòng đơn hoặc sản phẩm đã có");
        }
        if (productName == null || productName.isBlank()) throw new IllegalArgumentException("Thiếu tên sản phẩm");
        var nativeLine = super.addOrderLine(new LockedPriceProduct(line, productName), Quantity.of(line.getQuantity()));
        details.add(new OrderLineDetail(line));
        return nativeLine;
    }

    @Override public MonetaryAmount getTotal() {
        if (getAllChargeLines().iterator().hasNext()) throw new IllegalStateException("Đơn có phụ phí ngoài phạm vi");
        long total = 0;
        for (var line : getOrderLines()) {
            if (!"VND".equals(line.getPrice().getCurrency().getCurrencyCode())) {
                throw new IllegalStateException("Đơn không dùng VND");
            }
            total = Math.addExact(total, line.getPrice().getNumber().longValueExact());
        }
        return Money.of(total, "VND");
    }

    public UUID getAttemptId() { return attemptId; }
    public String getOrderCode() { return orderCode; }
    public String getSellerNameSnapshot() { return sellerNameSnapshot; }
    public Instant getSoldAt() { return soldAt; }
    public PaymentInfo getPaymentInfo() { return paymentInfo; }
    public List<OrderLineDetail> getLineDetails() { return List.copyOf(details); }

    public void verifyReady(long expectedTotal) {
        if (!isOpen() || details.isEmpty() || getOrderLines().stream().count() != details.size()
                || getTotal().getNumber().longValueExact() != expectedTotal
                || !paymentInfo.matchesTotal(expectedTotal)) {
            throw new IllegalStateException("Đơn không khớp snapshot đã thanh toán");
        }
    }
}
