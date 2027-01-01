package vn.edu.qnu.toolstore.sale.domain;

import jakarta.persistence.AttributeOverride;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Embedded;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import java.util.Objects;
import java.util.UUID;
import org.salespointframework.order.Order.OrderIdentifier;

/** Kết quả bất biến dùng để tra cứu lại, không đọc lại tên/giá từ danh mục. */
@Embeddable
public class SaleResult {

    @Column(name = "result_attempt_id")
    private UUID attemptId;

    @Enumerated(EnumType.STRING)
    @Column(name = "result_state")
    private CheckoutState state;

    @Embedded
    @AttributeOverride(name = "orderId", column = @Column(name = "result_order_id"))
    private OrderIdentifier orderId;

    @Column(name = "result_order_code", length = 11)
    private String orderCode;
    @Column(name = "result_error_code")
    private String errorCode;
    @Column(name = "result_message", length = 1000)
    private String message;

    protected SaleResult() {
        // JPA
    }

    private SaleResult(UUID attemptId, CheckoutState state, OrderIdentifier orderId,
            String orderCode, String errorCode, String message) {
        this.attemptId = Objects.requireNonNull(attemptId);
        this.state = Objects.requireNonNull(state);
        this.orderId = orderId;
        this.orderCode = orderCode;
        this.errorCode = errorCode;
        this.message = message;
    }

    public static SaleResult completed(UUID attemptId, OrderIdentifier orderId, String orderCode) {
        if (orderId == null || orderCode == null || !orderCode.matches("DH-[A-Z0-9]{8}")) {
            throw new IllegalArgumentException("Thông tin đơn hoàn tất không hợp lệ");
        }
        return new SaleResult(attemptId, CheckoutState.COMPLETED, orderId, orderCode, null, null);
    }

    public static SaleResult failed(UUID attemptId, String reason) {
        if (reason == null || reason.isBlank() || reason.length() > 1000) {
            throw new IllegalArgumentException("Thiếu lý do thất bại đã xác định");
        }
        return new SaleResult(attemptId, CheckoutState.FAILED, null, null, "SALE_FAILED", reason);
    }

    public static SaleResult status(UUID attemptId, CheckoutState state) {
        if (state == CheckoutState.COMPLETED || state == CheckoutState.FAILED) {
            throw new IllegalArgumentException("Phải trả lại kết quả đã lưu");
        }
        return new SaleResult(attemptId, state, null, null, null, null);
    }

    public UUID getAttemptId() { return attemptId; }
    public CheckoutState getState() { return state; }
    public OrderIdentifier getOrderId() { return orderId; }
    public String getOrderCode() { return orderCode; }
    public String getErrorCode() { return errorCode; }
    public String getMessage() { return message; }
}
