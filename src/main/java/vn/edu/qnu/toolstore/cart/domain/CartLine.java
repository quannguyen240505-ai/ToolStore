package vn.edu.qnu.toolstore.cart.domain;

import org.springframework.modulith.NamedInterface;
import jakarta.persistence.AttributeOverride;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Embedded;
import java.util.Objects;
import org.salespointframework.catalog.Product.ProductIdentifier;

@Embeddable
@NamedInterface(name = "domain", propagate = false)
public class CartLine {

    @Embedded
    @AttributeOverride(name = "productId", column = @Column(name = "product_id", nullable = false))
    private ProductIdentifier productId;

    @Column(nullable = false)
    private String sku;

    @Column(nullable = false)
    private int quantity;

    @Column(name = "last_seen_unit_price_vnd", nullable = false)
    private long lastSeenUnitPriceVnd;

    protected CartLine() {
        // JPA
    }

    public CartLine(ProductIdentifier productId, String sku, int quantity, long lastSeenUnitPriceVnd) {
        this.productId = Objects.requireNonNull(productId);
        if (sku == null || sku.isBlank() || quantity <= 0 || lastSeenUnitPriceVnd <= 0) {
            throw new IllegalArgumentException("Dòng giỏ hàng không hợp lệ");
        }
        // Dòng đã lưu phải có thành tiền biểu diễn được bằng long VND.
        Math.multiplyExact((long) quantity, lastSeenUnitPriceVnd);
        this.sku = sku;
        this.quantity = quantity;
        this.lastSeenUnitPriceVnd = lastSeenUnitPriceVnd;
    }

    public ProductIdentifier getProductId() {
        return productId;
    }

    public String getSku() {
        return sku;
    }

    public int getQuantity() {
        return quantity;
    }

    public long getLastSeenUnitPriceVnd() {
        return lastSeenUnitPriceVnd;
    }
}

