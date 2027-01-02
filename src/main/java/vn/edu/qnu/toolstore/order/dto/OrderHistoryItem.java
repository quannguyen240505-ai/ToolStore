package vn.edu.qnu.toolstore.order.dto;

import java.time.Instant;
import org.salespointframework.order.OrderStatus;

public class OrderHistoryItem extends OrderSummaryView {
    private final String sellerName;

    public OrderHistoryItem(String code, Instant soldAt, OrderStatus status, long totalVnd, String sellerName) {
        super(code, soldAt, status, totalVnd);
        this.sellerName = sellerName;
    }

    public String getSellerName() {
        return sellerName;
    }
}
