package vn.edu.qnu.toolstore.inventory.repository;

import java.util.Optional;
import java.util.UUID;
import vn.edu.qnu.toolstore.inventory.domain.StockReceipt;

public interface StockReceiptLock {

    Optional<StockReceipt> lockById(UUID id);
}
