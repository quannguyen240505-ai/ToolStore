package vn.edu.qnu.toolstore.inventory.repository;

import org.salespointframework.catalog.Product.ProductIdentifier;
import org.springframework.data.jpa.repository.JpaRepository;
import vn.edu.qnu.toolstore.inventory.domain.InventoryMetadata;

public interface InventoryMetadataRepository extends JpaRepository<InventoryMetadata, ProductIdentifier>, InventoryMetadataLock {
}
