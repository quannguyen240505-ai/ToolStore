package vn.edu.qnu.toolstore.inventory.repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.salespointframework.inventory.UniqueInventoryItem;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class InventoryLockRepository {

    private final EntityManager entityManager;

    public InventoryLockRepository(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public List<UniqueInventoryItem> lockByProductIds(List<ProductIdentifier> productIds) {
        Objects.requireNonNull(productIds);
        if (productIds.isEmpty() || productIds.stream().anyMatch(Objects::isNull)
                || new HashSet<>(productIds).size() != productIds.size()) {
            throw new IllegalArgumentException("Product identifiers must be non-empty and unique");
        }
        // Take each inventory row lock in a fixed order, independent of the input order.
        return productIds.stream()
                .sorted(Comparator.comparing(ProductIdentifier::toString))
                .map(this::lockOne)
                .toList();
    }

    private UniqueInventoryItem lockOne(ProductIdentifier productId) {
        var item = entityManager.createQuery("""
                select item from UniqueInventoryItem item
                where item.product.id = :productId
                """, UniqueInventoryItem.class)
                .setParameter("productId", productId)
                .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                .getSingleResult();
        // A previous read in the same persistence context must not return stale stock.
        entityManager.refresh(item, LockModeType.PESSIMISTIC_WRITE);
        return item;
    }
}
