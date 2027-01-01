package vn.edu.qnu.toolstore.inventory.service;

import java.util.Objects;
import vn.edu.qnu.toolstore.inventory.StockView;
import vn.edu.qnu.toolstore.inventory.domain.InventoryMetadata;

/** Hỗ trợ ánh xạ dữ liệu nội bộ; không phải ranh giới kiểm tra quyền. */
final class StockViewMapper {
    private StockViewMapper() {}

    static StockView map(String sku, String name, int quantity,
            InventoryMetadata metadata, boolean includeMetadata) {
        Objects.requireNonNull(sku, "sku");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(metadata, "inventory metadata");
        var status = metadata.assess(quantity);
        return new StockView(sku, name, quantity, status,
                includeMetadata ? metadata.getThreshold() : null,
                includeMetadata ? metadata.getUpdatedAt() : null);
    }
}
