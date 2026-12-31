package vn.edu.qnu.toolstore.cart.repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.qnu.toolstore.cart.domain.CartMutationReceipt;
import vn.edu.qnu.toolstore.cart.domain.StaffCart;

@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class JpaStaffCartRepository implements StaffCartRepository {

    private final EntityManager entityManager;

    public JpaStaffCartRepository(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    public Optional<StaffCart> findByOwnerId(UserAccountIdentifier ownerId) {
        return entityManager.createQuery(
                        "select c from StaffCart c where c.ownerId = :ownerId", StaffCart.class)
                .setParameter("ownerId", Objects.requireNonNull(ownerId))
                .getResultList().stream().findFirst();
    }

    @Override
    public Optional<StaffCart> findById(UUID cartId) {
        return Optional.ofNullable(entityManager.find(StaffCart.class, Objects.requireNonNull(cartId)));
    }

    @Override
    public Optional<StaffCart> lockByOwner(UserAccountIdentifier ownerId) {
        var result = entityManager.createQuery(
                        "select c from StaffCart c where c.ownerId = :ownerId", StaffCart.class)
                .setParameter("ownerId", Objects.requireNonNull(ownerId))
                .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                .getResultList().stream().findFirst();
        // Làm mới dữ liệu đã đọc trước đó trong cùng transaction, trước khi thay đổi giỏ.
        result.ifPresent(cart -> entityManager.refresh(cart, LockModeType.PESSIMISTIC_WRITE));
        return result;
    }

    @Override
    public StaffCart save(StaffCart cart) {
        Objects.requireNonNull(cart);
        if (!entityManager.contains(cart)) {
            // Chỉ persist giỏ mới. Không merge bản detached có phiên bản cũ lên giỏ đã khóa.
            entityManager.persist(cart);
        }
        return cart;
    }

    @Override
    public Optional<CartMutationReceipt> findReceipt(UUID cartId, UUID requestId) {
        var key = new CartMutationReceipt.Key(Objects.requireNonNull(cartId), Objects.requireNonNull(requestId));
        return Optional.ofNullable(entityManager.find(CartMutationReceipt.class, key));
    }

    @Override
    public void saveReceipt(CartMutationReceipt receipt) {
        // INSERT thay vì merge: không được ghi đè biên nhận đã commit với cùng requestId.
        entityManager.persist(Objects.requireNonNull(receipt));
    }
}
