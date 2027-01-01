package vn.edu.qnu.toolstore.product;

import java.time.Instant;
import java.util.Objects;
import org.salespointframework.catalog.Product.ProductIdentifier;

public record ProductSnapshot(ProductIdentifier productId, String sku, String name, ProductStatus status,
        long unitPriceVnd, Instant asOf) {

    public ProductSnapshot {
        Objects.requireNonNull(productId, "productId must not be null");
        Objects.requireNonNull(sku, "sku must not be null");
        Objects.requireNonNull(name, "name must not be null");
        Objects.requireNonNull(status, "status must not be null");
        Objects.requireNonNull(asOf, "asOf must not be null");
        if (unitPriceVnd <= 0) {
            throw new IllegalArgumentException("unitPriceVnd must be positive");
        }
    }
}
