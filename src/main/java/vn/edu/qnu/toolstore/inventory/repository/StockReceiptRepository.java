package vn.edu.qnu.toolstore.inventory.repository;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.qnu.toolstore.inventory.domain.StockReceipt;

public interface StockReceiptRepository extends JpaRepository<StockReceipt, UUID> {

    @Transactional(propagation = Propagation.MANDATORY)
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from StockReceipt r where r.id = :id")
    Optional<StockReceipt> lockById(@Param("id") UUID id);
}
