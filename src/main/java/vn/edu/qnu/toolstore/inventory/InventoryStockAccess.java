package vn.edu.qnu.toolstore.inventory;

import java.util.List;
import java.util.Map;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.salespointframework.catalog.Product;

/**
 * Cung cấp các thao tác tồn kho dùng chung cho luồng PRD, CART và SALE đã được kiểm tra quyền.
 * Các thao tác ghi yêu cầu Transaction đang tồn tại và các khóa trước đó
 * theo Method Contracts của INV.
 */
public interface InventoryStockAccess {

    void initializeStock(Product product);

    /**
     * Hỗ trợ PRD tổng hợp dữ liệu tồn kho ở chế độ chỉ đọc. Bên gọi phải kiểm tra
     * quyền tài khoản và khả năng xem sản phẩm; includeMetadata chỉ true với vai trò quản lý.
     */
    StockView readStock(ProductIdentifier pid, String sku, String name, boolean includeMetadata);

    boolean hasStock(ProductIdentifier pid, int quantity);

    Map<ProductIdentifier, Integer> lockForSale(List<ProductIdentifier> ids);

    void recordStockChange(ProductIdentifier pid);
}
