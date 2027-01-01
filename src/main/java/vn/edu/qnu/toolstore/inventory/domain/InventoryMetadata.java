package vn.edu.qnu.toolstore.inventory.domain;

import jakarta.persistence.AttributeOverride;
import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import java.util.Objects;
import org.salespointframework.catalog.Product.ProductIdentifier;
import vn.edu.qnu.toolstore.inventory.StockStatus;

@Entity
@Table(name = "inventory_metadata")
public class InventoryMetadata {

    public static final int DEFAULT_THRESHOLD = 5;

    @EmbeddedId
    @AttributeOverride(name = "productId", column = @Column(name = "product_id"))
    private ProductIdentifier productId;

    @Column(nullable = false)
    private int threshold;

    @Column(nullable = false)
    private LocalDateTime updatedAt;

    protected InventoryMetadata() {
        // JPA
    }

    public InventoryMetadata(ProductIdentifier productId, LocalDateTime updatedAt) {
        this.productId = Objects.requireNonNull(productId);
        this.updatedAt = Objects.requireNonNull(updatedAt);
        this.threshold = DEFAULT_THRESHOLD;
    }

    public ProductIdentifier getProductId() {
        return productId;
    }

    public int getThreshold() {
        return threshold;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void changeThreshold(int value) {
        if (value < 0) {
            throw new IllegalArgumentException("Threshold must not be negative");
        }
        threshold = value;
    }

    public void markUpdated(LocalDateTime time) {
        updatedAt = Objects.requireNonNull(time);
    }

    // The quantity always comes from UniqueInventoryItem, never from metadata.
    public StockStatus assess(int quantity) {
        if (quantity < 0) {
            throw new IllegalArgumentException("Quantity must not be negative");
        }
        if (quantity == 0) {
            return StockStatus.OUT_OF_STOCK;
        }
        return quantity <= threshold ? StockStatus.LOW : StockStatus.NORMAL;
    }
}
