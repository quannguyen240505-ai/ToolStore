package vn.edu.qnu.toolstoremapping;

import jakarta.persistence.AttributeOverride;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Embedded;
import org.salespointframework.catalog.Product.ProductIdentifier;

@Embeddable
public class MappingOrderLineDetail {

    @Embedded
    @AttributeOverride(name = "productId", column = @Column(name = "product_id", nullable = false))
    private ProductIdentifier productId;
    private String skuSnapshot;
    private long unitPriceVnd;

    protected MappingOrderLineDetail() {
    }

    public MappingOrderLineDetail(ProductIdentifier productId, String skuSnapshot, long unitPriceVnd) {
        this.productId = productId;
        this.skuSnapshot = skuSnapshot;
        this.unitPriceVnd = unitPriceVnd;
    }

    public ProductIdentifier getProductId() {
        return productId;
    }

    public String getSkuSnapshot() {
        return skuSnapshot;
    }

    public long getUnitPriceVnd() {
        return unitPriceVnd;
    }
}
