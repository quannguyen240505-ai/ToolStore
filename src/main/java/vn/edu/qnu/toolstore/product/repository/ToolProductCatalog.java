package vn.edu.qnu.toolstore.product.repository;

import java.util.Optional;
import org.salespointframework.catalog.Catalog;
import org.springframework.context.annotation.Primary;
import vn.edu.qnu.toolstore.product.domain.ToolProduct;

@Primary
public interface ToolProductCatalog extends Catalog<ToolProduct>, ToolProductLock {

    Optional<ToolProduct> findBySkuIgnoreCase(String sku);

    boolean existsBySkuIgnoreCase(String sku);
}
