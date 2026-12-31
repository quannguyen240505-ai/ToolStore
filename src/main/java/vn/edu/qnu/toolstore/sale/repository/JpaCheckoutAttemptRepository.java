package vn.edu.qnu.toolstore.sale.repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.qnu.toolstore.sale.domain.CheckoutAttempt;
import vn.edu.qnu.toolstore.sale.domain.CheckoutState;

@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class JpaCheckoutAttemptRepository implements CheckoutAttemptRepository {

    private final EntityManager entityManager;

    public JpaCheckoutAttemptRepository(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    public Optional<CheckoutAttempt> findActive(UUID cartId) {
        return entityManager.createQuery(
                        "select a from CheckoutAttempt a where a.activeCartId = :cartId", CheckoutAttempt.class)
                .setParameter("cartId", Objects.requireNonNull(cartId)).getResultList().stream().findFirst();
    }

    @Override
    public Optional<CheckoutAttempt> findById(UUID id) {
        return Optional.ofNullable(entityManager.find(CheckoutAttempt.class, Objects.requireNonNull(id)));
    }

    @Override
    public List<CheckoutAttempt> findOpenBySessionId(String sessionId) {
        return List.copyOf(entityManager.createQuery("""
                select a from CheckoutAttempt a where a.sessionId = :sessionId and a.state = :state
                """, CheckoutAttempt.class)
                .setParameter("sessionId", Objects.requireNonNull(sessionId))
                .setParameter("state", CheckoutState.OPEN).getResultList());
    }

    @Override
    public CheckoutAttempt lockById(UUID id) {
        var attempt = entityManager.find(CheckoutAttempt.class, Objects.requireNonNull(id),
                LockModeType.PESSIMISTIC_WRITE);
        if (attempt == null) {
            throw new NoSuchElementException("Không tìm thấy lượt thanh toán");
        }
        // Đọc lại dữ liệu đã cache trước khi khóa, tránh xử lý OPEN cũ sau T1.
        entityManager.refresh(attempt, LockModeType.PESSIMISTIC_WRITE);
        return attempt;
    }

    @Override
    public CheckoutAttempt save(CheckoutAttempt attempt) {
        Objects.requireNonNull(attempt);
        if (!entityManager.contains(attempt)) {
            // Nếu vừa kết thúc OPEN cũ trong cùng transaction, phải ghi UPDATE
            // giải phóng active_cart_id trước INSERT lượt mới. Flush không phải commit.
            // Không merge một snapshot detached qua kết quả đã commit.
            entityManager.flush();
            entityManager.persist(attempt);
        }
        return attempt;
    }
}
