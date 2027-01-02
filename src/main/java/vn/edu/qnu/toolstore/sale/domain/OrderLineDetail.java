package vn.edu.qnu.toolstore.sale.domain;

import jakarta.persistence.AttributeOverride;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Embedded;
import org.salespointframework.catalog.Product.ProductIdentifier;

/** Dữ liệu lịch sử bổ sung cho native OrderLine, không truy xuất catalog khi xem đơn. */
@Embeddable
@org.springframework.modulith.NamedInterface(value = "order-read", propagate = false)
public class OrderLineDetail {
    @Embedded
    @AttributeOverride(name = "productId", column = @Column(name = "product_id", nullable = false))
    private ProductIdentifier productId;
    @Column(nullable = false)
    private String sku;
    @Column(name = "unit_price_vnd", nullable = false)
    private long unitPriceVnd;

    protected OrderLineDetail() { }

    OrderLineDetail(CheckoutLine line) {
        productId = line.getProductId();
        sku = line.getSku();
        unitPriceVnd = line.getUnitPriceVnd();
    }

    public ProductIdentifier getProductId() { return productId; }
    public String getSku() { return sku; }
    public long getUnitPriceVnd() { return unitPriceVnd; }
}
