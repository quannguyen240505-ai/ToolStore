package vn.edu.qnu.toolstore.inventory.repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.qnu.toolstore.inventory.domain.StockReceipt;

public class StockReceiptLockImpl implements StockReceiptLock {

    private final EntityManager entityManager;

    public StockReceiptLockImpl(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<StockReceipt> lockById(UUID id) {
        var entity = entityManager.find(StockReceipt.class, id, LockModeType.PESSIMISTIC_WRITE);
        if (entity != null) {
            // Khóa trước khi thay đổi dữ liệu; refresh Entity ngay cả khi Transaction đã đọc Entity trước đó.
            entityManager.refresh(entity, LockModeType.PESSIMISTIC_WRITE);
        }
        return Optional.ofNullable(entity);
    }
}
