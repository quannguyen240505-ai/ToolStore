package vn.edu.qnu.toolstore.inventory.repository;

import java.util.Optional;
import org.salespointframework.catalog.Product.ProductIdentifier;
import vn.edu.qnu.toolstore.inventory.domain.InventoryMetadata;

public interface InventoryMetadataLock {

    Optional<InventoryMetadata> lockById(ProductIdentifier productId);
}
