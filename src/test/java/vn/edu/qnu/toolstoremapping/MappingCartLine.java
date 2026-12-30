package vn.edu.qnu.toolstoremapping;

import jakarta.persistence.AttributeOverride;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Embedded;
import org.salespointframework.catalog.Product.ProductIdentifier;

@Embeddable
public class MappingCartLine {

    @Embedded
    @AttributeOverride(name = "productId", column = @Column(name = "product_id", nullable = false))
    private ProductIdentifier productId;
    private String sku;
    private int quantity;
    private long lastSeenUnitPriceVnd;

    protected MappingCartLine() {
    }

    public MappingCartLine(ProductIdentifier productId, String sku, int quantity, long lastSeenUnitPriceVnd) {
        this.productId = productId;
        this.sku = sku;
        this.quantity = quantity;
        this.lastSeenUnitPriceVnd = lastSeenUnitPriceVnd;
    }

    public ProductIdentifier getProductId() {
        return productId;
    }

    public int getQuantity() {
        return quantity;
    }
}
