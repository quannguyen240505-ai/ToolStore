package vn.edu.qnu.toolstore.inventory;

import java.time.LocalDateTime;

/** Dữ liệu tồn kho chỉ đọc. Service chịu trách nhiệm kiểm tra quyền. */
public record StockView(String sku, String name, int quantity,
        StockStatus status, Integer threshold, LocalDateTime updatedAt) {
}
