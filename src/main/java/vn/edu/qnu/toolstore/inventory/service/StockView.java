package vn.edu.qnu.toolstore.inventory.service;

import java.time.LocalDateTime;
import vn.edu.qnu.toolstore.inventory.domain.StockStatus;

/** Read-only inventory view. Authorization belongs to the service. */
public record StockView(String sku, String name, int quantity,
        StockStatus status, Integer threshold, LocalDateTime updatedAt) {
}
