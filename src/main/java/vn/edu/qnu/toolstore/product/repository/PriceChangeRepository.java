package vn.edu.qnu.toolstore.product.repository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import vn.edu.qnu.toolstore.product.domain.PriceChange;

/** Repository truy xuất lịch sử {@link PriceChange} theo mốc hiệu lực và revision. */
public interface PriceChangeRepository extends Repository<PriceChange, UUID> {

    Optional<PriceChange> findFirstByProductIdAndEffectiveAtLessThanEqualOrderByEffectiveAtDescRevisionDesc(
            ProductIdentifier productId, Instant at);

    Optional<PriceChange> findFirstByProductIdAndEffectiveAtGreaterThanOrderByEffectiveAtAscRevisionDesc(
            ProductIdentifier productId, Instant at);

    default Optional<PriceChange> latestEffective(ProductIdentifier pid, Instant at) {
        return findFirstByProductIdAndEffectiveAtLessThanEqualOrderByEffectiveAtDescRevisionDesc(pid, at);
    }

    default Optional<PriceChange> latestPending(ProductIdentifier pid, Instant at) {
        return findFirstByProductIdAndEffectiveAtGreaterThanOrderByEffectiveAtAscRevisionDesc(pid, at);
    }

    @Query("select coalesce(max(p.revision), 0) from PriceChange p where p.productId = :pid")
    long lastRevision(@Param("pid") ProductIdentifier pid);

    PriceChange save(PriceChange change);
}
