package vn.edu.qnu.toolstore.product.repository;

import java.util.Optional;
import org.salespointframework.catalog.Product.ProductIdentifier;
import vn.edu.qnu.toolstore.product.domain.ToolProduct;

public interface ToolProductLock {

    Optional<ToolProduct> lockById(ProductIdentifier id);
}
