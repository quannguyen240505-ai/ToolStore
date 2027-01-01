package vn.edu.qnu.toolstore.sale.domain;

import jakarta.persistence.AttributeOverride;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Embedded;
import java.util.Objects;
import org.salespointframework.catalog.Product.ProductIdentifier;

/** Snapshot bất biến tại lúc xác nhận tổng tiền. Không tham chiếu giá hiện hành của Product. */
@Embeddable
public class CheckoutLine {

    @Embedded
    @AttributeOverride(name = "productId", column = @Column(name = "product_id", nullable = false))
    private ProductIdentifier productId;
    @Column(nullable = false)
    private String sku;
    @Column(nullable = false)
    private int quantity;
    @Column(name = "unit_price_vnd", nullable = false)
    private long unitPriceVnd;

    protected CheckoutLine() {
        // JPA
    }

    public CheckoutLine(ProductIdentifier productId, String sku, int quantity, long unitPriceVnd) {
        this.productId = Objects.requireNonNull(productId);
        if (sku == null || sku.isBlank() || quantity <= 0 || unitPriceVnd <= 0) {
            throw new IllegalArgumentException("Dòng thanh toán không hợp lệ");
        }
        Math.multiplyExact((long) quantity, unitPriceVnd);
        this.sku = sku;
        this.quantity = quantity;
        this.unitPriceVnd = unitPriceVnd;
    }

    public ProductIdentifier getProductId() { return productId; }
    public String getSku() { return sku; }
    public int getQuantity() { return quantity; }
    public long getUnitPriceVnd() { return unitPriceVnd; }

    public long lineTotalVnd() {
        return Math.multiplyExact((long) quantity, unitPriceVnd);
    }
}
