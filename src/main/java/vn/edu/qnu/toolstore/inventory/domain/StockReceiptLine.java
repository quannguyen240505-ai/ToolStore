package vn.edu.qnu.toolstore.inventory.domain;

import jakarta.persistence.AttributeOverride;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Embedded;
import java.util.Objects;
import org.salespointframework.catalog.Product.ProductIdentifier;

@Embeddable
public class StockReceiptLine {

    @Embedded
    @AttributeOverride(name = "productId", column = @Column(name = "product_id", nullable = false))
    private ProductIdentifier productId;

    @Column(nullable = false)
    private int quantity;

    private String skuSnapshot;
    private String nameSnapshot;

    private Integer quantityBefore;
    private Integer quantityAfter;

    protected StockReceiptLine() {
        // JPA
    }

    StockReceiptLine(ProductIdentifier productId, int quantity) {
        this.productId = Objects.requireNonNull(productId);
        changeQuantity(quantity);
    }

    public ProductIdentifier getProductId() {
        return productId;
    }

    public int getQuantity() {
        return quantity;
    }

    public String getSkuSnapshot() { return skuSnapshot; }

    public String getNameSnapshot() { return nameSnapshot; }

    void recordProduct(String sku, String name) {
        skuSnapshot = Objects.requireNonNull(sku);
        nameSnapshot = Objects.requireNonNull(name);
    }

    public Integer getQuantityBefore() {
        return quantityBefore;
    }

    public Integer getQuantityAfter() {
        return quantityAfter;
    }

    void changeQuantity(int value) {
        if (value <= 0) {
            throw new IllegalArgumentException("Receipt quantity must be positive");
        }
        quantity = value;
        quantityBefore = null;
        quantityAfter = null;
    }

    void recordStock(StockChange change) {
        Objects.requireNonNull(change);
        if (Math.addExact(change.quantityBefore(), quantity) != change.quantityAfter()) {
            throw new IllegalArgumentException("Stock change does not match receipt quantity");
        }
        quantityBefore = change.quantityBefore();
        quantityAfter = change.quantityAfter();
    }

    boolean hasStockSnapshot() {
        return quantityBefore != null && quantityAfter != null;
    }
}
