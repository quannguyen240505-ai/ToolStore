package vn.edu.qnu.toolstore.inventory;

import java.time.LocalDateTime;

/** Read-only inventory view. Authorization belongs to the service. */
public record StockView(String sku, String name, int quantity,
        StockStatus status, Integer threshold, LocalDateTime updatedAt) {
}
