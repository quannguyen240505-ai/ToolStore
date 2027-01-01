package vn.edu.qnu.toolstore.product.service;

import org.salespointframework.catalog.Product;
import org.salespointframework.catalog.Product.ProductIdentifier;
import vn.edu.qnu.toolstore.product.dto.ProductStockView;

/**
 * Internal PRD adapter to inventory storage until INV InventoryService (Issue #9) is integrated.
 * ProductCatalogService never depends on this gateway.
 */
interface ProductStockGateway {

    void initializeStock(Product product);

    ProductStockView findStock(ProductIdentifier productId, boolean includeThreshold);
}
