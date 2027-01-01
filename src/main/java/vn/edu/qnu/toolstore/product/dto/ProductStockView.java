package vn.edu.qnu.toolstore.product.dto;

import java.time.LocalDateTime;
import vn.edu.qnu.toolstore.inventory.domain.StockStatus;

/** Read-only stock summary joined by ProductBrowseService; threshold and updatedAt are omitted for STAFF. */
public record ProductStockView(int quantity, StockStatus status, Integer threshold, LocalDateTime updatedAt) {
}
