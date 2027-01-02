package vn.edu.qnu.toolstore.cart.support;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.salespointframework.catalog.Product;
import org.salespointframework.catalog.Product.ProductIdentifier;
import vn.edu.qnu.toolstore.inventory.InventoryStockAccess;
import vn.edu.qnu.toolstore.inventory.StockStatus;
import vn.edu.qnu.toolstore.inventory.StockView;
import vn.edu.qnu.toolstore.product.ProductCatalogService;
import vn.edu.qnu.toolstore.product.ProductSnapshot;
import vn.edu.qnu.toolstore.product.ProductStatus;

/** Fixture chỉ dùng để kiểm việc gọi interface thật, không phải implementation Spring/MySQL. */
public class CatalogInventoryFixture implements ProductCatalogService, InventoryStockAccess {

    public final Map<ProductIdentifier, ProductSnapshot> products = new HashMap<>();
    public final Map<ProductIdentifier, Product> nativeProducts = new HashMap<>();
    public final Map<ProductIdentifier, Integer> quantities = new HashMap<>();
    public final List<String> calls = new ArrayList<>();
    public Map<ProductIdentifier, Integer> lockedOverride;
    public List<ProductIdentifier> lockedProducts = List.of();
    public List<ProductIdentifier> lockedInventory = List.of();

    @Override public Product getProduct(ProductIdentifier pid) {
        return java.util.Objects.requireNonNull(nativeProducts.get(pid));
    }
    @Override public boolean isActive(ProductIdentifier pid) {
        return products.get(pid).status() == ProductStatus.ACTIVE;
    }
    @Override public ProductSnapshot getSaleProduct(ProductIdentifier pid, Instant asOf) {
        calls.add("read-product");
        var product = java.util.Objects.requireNonNull(products.get(pid));
        if (!product.asOf().equals(asOf)) throw new IllegalStateException("unexpected asOf");
        return product;
    }
    @Override public void lockProducts(List<ProductIdentifier> ids) {
        calls.add("lock-products");
        lockedProducts = List.copyOf(ids);
    }
    @Override public void initializeStock(Product product) {
        throw new AssertionError("Không khởi tạo tồn");
    }
    @Override public StockView readStock(ProductIdentifier pid, String sku, String name, boolean includeMetadata) {
        if (includeMetadata) throw new AssertionError("Không được đọc metadata quản lý");
        calls.add("read-stock");
        var qty = quantities.get(pid);
        if (qty == null) throw new IllegalStateException("missing stock");
        return new StockView(sku, name, qty, qty == 0 ? StockStatus.OUT_OF_STOCK : StockStatus.NORMAL,
                null, null);
    }
    @Override public boolean hasStock(ProductIdentifier pid, int quantity) {
        return quantities.get(pid) >= quantity;
    }
    @Override public Map<ProductIdentifier, Integer> lockForSale(List<ProductIdentifier> ids) {
        calls.add("lock-inventory");
        lockedInventory = List.copyOf(ids);
        return lockedOverride == null ? Map.copyOf(quantities) : lockedOverride;
    }
    @Override public void recordStockChange(ProductIdentifier pid) {
        throw new AssertionError("Chưa hoàn tất order thì không ghi metadata");
    }
}
