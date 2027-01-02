package vn.edu.qnu.toolstore.order.dto;

import java.time.Instant;
import org.salespointframework.order.OrderStatus;

/** Dữ liệu tối thiểu được phép trả cho STAFF không sở hữu đơn. */
public class OrderSummaryView {
    private final String code;
    private final Instant soldAt;
    private final OrderStatus status;
    private final long totalVnd;

    public OrderSummaryView(String code, Instant soldAt, OrderStatus status, long totalVnd) {
        this.code = code;
        this.soldAt = soldAt;
        this.status = status;
        this.totalVnd = totalVnd;
    }

    public String getCode() {
        return code;
    }

    public Instant getSoldAt() {
        return soldAt;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public long getTotalVnd() {
        return totalVnd;
    }
}
