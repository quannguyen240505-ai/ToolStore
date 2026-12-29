package vn.edu.qnu.toolstore.inventory.repository;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.qnu.toolstore.inventory.domain.InventoryMetadata;

public interface InventoryMetadataRepository extends JpaRepository<InventoryMetadata, ProductIdentifier> {

    @Transactional(propagation = Propagation.MANDATORY)
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from InventoryMetadata m where m.productId = :productId")
    Optional<InventoryMetadata> lockById(@Param("productId") ProductIdentifier productId);
}
