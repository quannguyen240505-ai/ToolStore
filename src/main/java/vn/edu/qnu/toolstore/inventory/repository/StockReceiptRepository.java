package vn.edu.qnu.toolstore.inventory.repository;

import java.util.UUID;
import java.util.List;
import vn.edu.qnu.toolstore.inventory.domain.ReceiptState;
import org.springframework.data.jpa.repository.JpaRepository;
import vn.edu.qnu.toolstore.inventory.domain.StockReceipt;

public interface StockReceiptRepository extends JpaRepository<StockReceipt, UUID>, StockReceiptLock {
    List<StockReceipt> findByState(ReceiptState state);
}
