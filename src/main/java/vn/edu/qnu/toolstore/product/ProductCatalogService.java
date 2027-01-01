package vn.edu.qnu.toolstore.product;

import java.time.Instant;
import java.util.List;
import org.salespointframework.catalog.Product;
import org.salespointframework.catalog.Product.ProductIdentifier;

/** Shared read and lock contract of the product catalog for INV, CART and SALE. */
public interface ProductCatalogService {

    Product getProduct(ProductIdentifier pid);

    boolean isActive(ProductIdentifier pid);

    ProductSnapshot getSaleProduct(ProductIdentifier pid, Instant asOf);

    void lockProducts(List<ProductIdentifier> ids);
}
