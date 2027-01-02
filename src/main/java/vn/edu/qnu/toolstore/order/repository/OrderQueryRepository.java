package vn.edu.qnu.toolstore.order.repository;

import java.util.Optional;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import vn.edu.qnu.toolstore.sale.domain.ToolStoreOrder;

/** Repository chỉ đọc; không có thao tác ghi đơn. */
public interface OrderQueryRepository {
    Page<ToolStoreOrder> findCompleted(Pageable page);
    Page<ToolStoreOrder> findCompletedBySeller(UserAccountIdentifier id, Pageable page);
    Optional<ToolStoreOrder> findCompletedByCode(String code);
    Optional<ToolStoreOrder> findCompletedByCodeAndSeller(String code, UserAccountIdentifier id);
}
