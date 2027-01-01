package vn.edu.qnu.toolstore.inventory;

import java.util.List;
import java.util.Map;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.salespointframework.catalog.Product;

/**
 * Shared inventory operations for authorized PRD, CART and SALE workflows.
 * Write participants require an existing transaction and preceding locks
 * according to the INV method contracts.
 */
public interface InventoryStockAccess {

    void initializeStock(Product product);

    /**
     * Read-only composition helper for PRD. The caller must authorize the
     * account and product visibility; includeMetadata is true only for management.
     */
    StockView readStock(ProductIdentifier pid, String sku, String name, boolean includeMetadata);

    boolean hasStock(ProductIdentifier pid, int quantity);

    Map<ProductIdentifier, Integer> lockForSale(List<ProductIdentifier> ids);

    void recordStockChange(ProductIdentifier pid);
}
