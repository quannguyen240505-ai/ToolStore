package vn.edu.qnu.toolstore.product.repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.qnu.toolstore.product.domain.ToolProduct;

class ToolProductLockImpl implements ToolProductLock {

    private final EntityManager entityManager;

    ToolProductLockImpl(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<ToolProduct> lockById(ProductIdentifier id) {
        var product = entityManager.find(ToolProduct.class, id, LockModeType.PESSIMISTIC_WRITE);
        if (product != null) {
            // Refresh even if this transaction already loaded an earlier snapshot of the product.
            entityManager.refresh(product, LockModeType.PESSIMISTIC_WRITE);
        }
        return Optional.ofNullable(product);
    }
}
