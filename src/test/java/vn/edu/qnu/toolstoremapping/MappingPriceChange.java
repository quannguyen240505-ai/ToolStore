package vn.edu.qnu.toolstoremapping;

import jakarta.persistence.AttributeOverride;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import java.util.UUID;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;

@Entity
@Table(name = "m03_price_change",
        uniqueConstraints = @UniqueConstraint(columnNames = {"product_id", "revision"}))
public class MappingPriceChange {

    @Id
    private UUID id = UUID.randomUUID();

    @Embedded
    @AttributeOverride(name = "productId", column = @Column(name = "product_id", nullable = false))
    private ProductIdentifier productId;

    @Column(nullable = false)
    private long revision;
    private long priceVnd;

    @Embedded
    @AttributeOverride(name = "userAccountId", column = @Column(name = "updated_by", nullable = false))
    private UserAccountIdentifier updatedBy;

    private Instant updatedAt;
    private Instant effectiveAt;

    protected MappingPriceChange() {
    }

    public MappingPriceChange(ProductIdentifier productId, long revision, long priceVnd,
            UserAccountIdentifier updatedBy, Instant updatedAt, Instant effectiveAt) {
        this.productId = productId;
        this.revision = revision;
        this.priceVnd = priceVnd;
        this.updatedBy = updatedBy;
        this.updatedAt = updatedAt;
        this.effectiveAt = effectiveAt;
    }

    public long getPriceVnd() {
        return priceVnd;
    }
}
