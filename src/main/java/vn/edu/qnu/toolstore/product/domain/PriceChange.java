package vn.edu.qnu.toolstore.product.domain;

import jakarta.persistence.AttributeOverride;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;

/** Bản ghi lịch sử cập nhật giá bất biến của sản phẩm, có hiệu lực từ mốc {@code effectiveAt}. */
@Entity
@Table(name = "price_change",
        uniqueConstraints = @UniqueConstraint(name = "uk_price_change_product_revision",
                columnNames = {"product_id", "revision"}),
        indexes = @Index(name = "idx_price_change_product_effective",
                columnList = "product_id, effective_at, revision"))
public class PriceChange {

    @Id
    private UUID id;

    @Embedded
    @AttributeOverride(name = "productId", column = @Column(name = "product_id", nullable = false, updatable = false))
    private ProductIdentifier productId;

    @Column(nullable = false, updatable = false)
    private long revision;

    @Column(name = "price_vnd", nullable = false, updatable = false)
    private long priceVnd;

    @Embedded
    @AttributeOverride(name = "userAccountId", column = @Column(name = "updated_by", nullable = false, updatable = false))
    private UserAccountIdentifier updatedBy;

    @Column(name = "updated_by_name", nullable = false, updatable = false)
    private String updatedByName;

    @Column(name = "updated_at", nullable = false, updatable = false)
    private Instant updatedAt;

    @Column(name = "effective_at", nullable = false, updatable = false)
    private Instant effectiveAt;

    protected PriceChange() {
    }

    public PriceChange(ProductIdentifier productId, long revision, long priceVnd, UserAccountIdentifier updatedBy,
            String updatedByName, Instant updatedAt, Instant effectiveAt) {
        this.id = UUID.randomUUID();
        this.productId = Objects.requireNonNull(productId, "productId must not be null");
        if (revision <= 0) {
            throw new IllegalArgumentException("revision must be positive");
        }
        if (priceVnd <= 0) {
            throw new IllegalArgumentException("priceVnd must be positive");
        }
        this.revision = revision;
        this.priceVnd = priceVnd;
        this.updatedBy = Objects.requireNonNull(updatedBy, "updatedBy must not be null");
        this.updatedByName = (updatedByName == null || updatedByName.isBlank())
                ? updatedBy.toString() : updatedByName.strip();
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt must not be null");
        this.effectiveAt = Objects.requireNonNull(effectiveAt, "effectiveAt must not be null");
    }

    public UUID getId() {
        return id;
    }

    public ProductIdentifier getProductId() {
        return productId;
    }

    public long getRevision() {
        return revision;
    }

    public long getPriceVnd() {
        return priceVnd;
    }

    public UserAccountIdentifier getUpdatedBy() {
        return updatedBy;
    }

    public String getUpdatedByName() {
        return updatedByName;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Instant getEffectiveAt() {
        return effectiveAt;
    }
}
