package vn.edu.qnu.toolstore.inventory.repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.qnu.toolstore.inventory.domain.InventoryMetadata;

public class InventoryMetadataLockImpl implements InventoryMetadataLock {

    private final EntityManager entityManager;

    public InventoryMetadataLockImpl(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<InventoryMetadata> lockById(ProductIdentifier productId) {
        var entity = entityManager.find(InventoryMetadata.class, productId, LockModeType.PESSIMISTIC_WRITE);
        if (entity != null) {
            // Khóa trước khi thay đổi dữ liệu; refresh Entity ngay cả khi Transaction đã đọc Entity trước đó.
            entityManager.refresh(entity, LockModeType.PESSIMISTIC_WRITE);
        }
        return Optional.ofNullable(entity);
    }
}
