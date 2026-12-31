package vn.edu.qnu.toolstore.sale.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import vn.edu.qnu.toolstore.sale.domain.CheckoutAttempt;

public interface CheckoutAttemptRepository {

    Optional<CheckoutAttempt> findActive(UUID cartId);
    Optional<CheckoutAttempt> findById(UUID id);
    List<CheckoutAttempt> findOpenBySessionId(String sessionId);

    // Chỉ khóa lượt sau khi caller khóa giỏ; ứng viên đọc trước không phải bằng chứng trạng thái.
    CheckoutAttempt lockById(UUID id);

    CheckoutAttempt save(CheckoutAttempt attempt);
}
